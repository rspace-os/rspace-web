import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { HttpResponse, http } from "msw";
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";
import { NOTIFICATION_COUNTS_EVENT } from "@/hooks/websockets/notificationCounts";

type AjaxEventHandler = (event: unknown, xhr: unknown, settings: { url?: string }, error?: string) => void;
type JQueryObject = {
  append: (content: unknown) => JQueryObject;
  find: (selector: string) => JQueryObject;
  on: (event: string, handler: AjaxEventHandler) => JQueryObject;
  remove: () => JQueryObject;
};
type JQuery = ((target: unknown) => JQueryObject) & {
  fn: Record<string, unknown> & { ready: (callback: (jq: JQuery) => void) => unknown };
};
type LegacyGlobals = typeof globalThis & {
  $: JQuery;
  Mustache: { render: (template: string, view: { id: number }) => string };
  RS: { msg: (key: string) => string; ajaxFailed: () => void; defaultConfirm: () => void };
  showCommunicationUpdates: () => void;
  _showCommunicationUpdates: boolean;
  _specialMessagesTimer: unknown;
  _cachedSpecialMessagesHtmlResponse: unknown;
  SPECIAL_MESSAGES_RECHECK_DELAY_MS: number;
  SPECIAL_MESSAGES_TIMEOUT_MS: number;
};

const legacy = globalThis as LegacyGlobals;
const MESSAGES_URL = "/dashboard/ajax/specialMessages";
const TEMPLATES =
  '<div id="REQUEST_SHARE_RECORD-template"><form class="specialMsgUpdate"><input name="messageOrRequestId" value="{{id}}"></form></div>';
// The delayed read and the AJAX deadline run only when a test fires them; these delays mark their timers.
const RECHECK_DELAY_MS = 3_141_592;
const TIMEOUT_MS = 2_718_281;

type SpecialMessages = Array<{ id: number }>;
type Reply = SpecialMessages | "error";
type HeldReply = { started: () => void; reply: Promise<Reply> };
/** What the server lists once the queued replies are used up. */
let specialMessages: SpecialMessages = [];
/** Replies given first, in order: a list, "error" for a failed request, or a reply the test holds. */
let queuedReplies: Array<Reply | HeldReply> = [];
/** Special-message reads sent, counted when jQuery sends them. */
let sent = 0;
/** How each special-message read ended, in the order they ended. */
let outcomes: Array<"success" | "error" | "timeout"> = [];

const ajaxFailed = vi.fn();
const controlledTimers = new Map<object, { ms: number; run: () => void }>();
const realSetTimeout = globalThis.setTimeout;
const realClearTimeout = globalThis.clearTimeout;

function loadScript(path: string) {
  runLegacyScript(readFileSync(resolve(__dirname, "../../../scripts", path), "utf8"));
}

function fireTimer(ms: number) {
  const entry = [...controlledTimers].find(([, timer]) => timer.ms === ms);
  if (!entry) throw new Error(`no pending timer of ${ms} ms`);
  controlledTimers.delete(entry[0]);
  entry[1].run();
}

const recheckPending = () => [...controlledTimers.values()].some((timer) => timer.ms === RECHECK_DELAY_MS);
/** Runs the pending delayed read or retry. */
const runRecheck = () => fireTimer(RECHECK_DELAY_MS);
/** Makes the oldest special-message read still in flight time out. */
const timeOutOldestRead = () => fireTimer(TIMEOUT_MS);

async function delivered(count: number) {
  await vi.waitFor(() => expect(outcomes).toHaveLength(count));
}

/** Waits until every read sent so far has been delivered. */
async function settled() {
  await vi.waitFor(() => expect(outcomes).toHaveLength(sent));
}

function pushCounts(specialMessageCount: number) {
  window.dispatchEvent(
    new CustomEvent(NOTIFICATION_COUNTS_EVENT, {
      detail: { notificationCount: 0, messageCount: 0, specialMessageCount },
    }),
  );
}

function shownMessageIds(): Array<string> {
  return [...document.querySelectorAll<HTMLInputElement>(".toast-container input[name='messageOrRequestId']")].map(
    (input) => input.value,
  );
}

/** Queues a reply the server sends only when the test releases it. */
function holdNextReply() {
  let markStarted: () => void = () => {};
  let release: (reply: Reply) => void = () => {};
  const started = new Promise<void>((done) => (markStarted = done));
  queuedReplies.push({ started: () => markStarted(), reply: new Promise((done) => (release = done)) });
  return { started, release };
}

function toastFor(id: number): Element {
  const toast = document.querySelector(`.toast-container input[value='${id}']`)?.closest(".toast-item");
  if (!toast) throw new Error(`no toast for special message ${id}`);
  return toast;
}

/** Clicks the dismiss button of a shown special message; the dismissal request succeeds. */
function dismiss(id: number) {
  toastFor(id)
    .querySelector("form")
    ?.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
}

/** Closes a shown special message with the toast's close button, which tells the server nothing. */
function close(id: number) {
  toastFor(id).querySelector<HTMLElement>(".toast-item-close")?.click();
}

/** Lets the four reads of a change fail: the immediate read, the delayed read and its two retries. */
async function failWholeChange(specialMessageCount: number) {
  queuedReplies.push("error", "error", "error", "error");
  const before = outcomes.length;
  pushCounts(specialMessageCount);
  await delivered(before + 1);
  for (let i = 2; i <= 4; i++) {
    runRecheck();
    await delivered(before + i);
  }
  expect(outcomes.slice(before)).toEqual(["error", "error", "error", "error"]);
  expect(recheckPending()).toBe(false);
}

describe("special messages from notification counts", () => {
  beforeAll(() => {
    globalThis.setTimeout = ((run: () => void, ms?: number, ...args: Array<unknown>) => {
      if (ms === RECHECK_DELAY_MS || ms === TIMEOUT_MS) {
        const handle = {};
        controlledTimers.set(handle, { ms, run });
        return handle;
      }
      return realSetTimeout(run, ms, ...args);
    }) as typeof setTimeout;
    globalThis.clearTimeout = ((handle: Parameters<typeof clearTimeout>[0]) => {
      if (!controlledTimers.delete(handle as object)) realClearTimeout(handle);
    }) as typeof clearTimeout;

    loadScript("bower_components/jquery/dist/jquery.min.js");
    legacy.Mustache = { render: (template, view) => template.replace("{{id}}", String(view.id)) };
    legacy.RS = { msg: (key) => key, ajaxFailed, defaultConfirm: vi.fn() };
    // Run the script's ready handler now; the listing dialog it sets up is not under test.
    const ready = legacy.$.fn.ready;
    legacy.$.fn.ready = (callback) => callback(legacy.$);
    legacy.$.fn.dialog = () => legacy.$;
    loadScript("pages/messaging/notifications.js");
    legacy.$.fn.ready = ready;
    legacy.SPECIAL_MESSAGES_RECHECK_DELAY_MS = RECHECK_DELAY_MS;
    legacy.SPECIAL_MESSAGES_TIMEOUT_MS = TIMEOUT_MS;
    legacy._cachedSpecialMessagesHtmlResponse = [TEMPLATES];
    // Like the plugin, the close button removes the toast and calls the close option.
    legacy.$.fn.toastmessage = (_command: string, options: { text: string; close?: () => void }) => {
      const toast = legacy.$(`<div class="toast-item"><div class="toast-item-close"></div>${options.text}</div>`);
      toast.find(".toast-item-close").on("click", () => {
        toast.remove();
        options.close?.();
      });
      legacy.$(".toast-container").append(toast);
      return toast;
    };
    const $document = legacy.$(document);
    $document.on("ajaxSend", (_event, _xhr, settings) => {
      if (settings.url === MESSAGES_URL) sent++;
    });
    $document.on("ajaxSuccess", (_event, _xhr, settings) => {
      if (settings.url === MESSAGES_URL) outcomes.push("success");
    });
    $document.on("ajaxError", (_event, _xhr, settings, error) => {
      if (settings.url === MESSAGES_URL) outcomes.push(error === "timeout" ? "timeout" : "error");
    });
  });

  afterAll(() => {
    globalThis.setTimeout = realSetTimeout;
    globalThis.clearTimeout = realClearTimeout;
  });

  beforeEach(() => {
    document.body.innerHTML = '<div class="toast-container"></div>';
    specialMessages = [];
    queuedReplies = [];
    server.use(
      http.get(MESSAGES_URL, () => {
        const reply = queuedReplies.shift() ?? specialMessages;
        const respond = (sentReply: Reply) =>
          sentReply === "error"
            ? new HttpResponse(null, { status: 500 })
            : HttpResponse.json({ data: sentReply.map((m) => ({ ...m, messageType: "REQUEST_SHARE_RECORD" })) });
        if (Array.isArray(reply) || reply === "error") return respond(reply);
        reply.started();
        return reply.reply.then(respond);
      }),
      http.post("/dashboard/ajax/messageStatus", () => HttpResponse.json({ data: true })),
    );
    // The script keeps its state between tests: two count changes with updates off start each test
    // with nothing pushed, pending or shown.
    legacy._showCommunicationUpdates = false;
    pushCounts(-1);
    pushCounts(0);
    controlledTimers.clear();
    legacy._specialMessagesTimer = null;
    sent = 0;
    outcomes = [];
    ajaxFailed.mockClear();
  });

  /** Shows special message 1 and runs its delayed read. */
  async function showFirstMessage() {
    legacy.showCommunicationUpdates();
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await delivered(1);
    runRecheck();
    await delivered(2);
    expect(shownMessageIds()).toEqual(["1"]);
    sent = 0;
    outcomes = [];
  }

  it("shows each special message once, including a new one after the count returns to its old value", async () => {
    legacy.showCommunicationUpdates();

    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await delivered(1);
    expect(shownMessageIds()).toEqual(["1"]);
    pushCounts(1);
    expect(sent).toBe(1);

    specialMessages = [];
    pushCounts(0);
    await delivered(2);
    specialMessages = [{ id: 2 }];
    pushCounts(1);
    await delivered(3);
    expect(shownMessageIds()).toEqual(["1", "2"]);

    runRecheck();
    await delivered(4);
    expect(shownMessageIds()).toEqual(["1", "2"]);
    expect(recheckPending()).toBe(false);
  });

  // The count is pushed before the sender's transaction commits, so the first fetch can miss the message.
  it("reads again after a delay, which finds a message the first read missed", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = [[]];
    specialMessages = [{ id: 1 }];

    pushCounts(1);
    await delivered(1);
    expect(shownMessageIds()).toEqual([]);
    runRecheck();
    await delivered(2);

    expect(shownMessageIds()).toEqual(["1"]);
    expect(recheckPending()).toBe(false);
  });

  it("reads twice per change and then stops, even when the list and the count stay apart", async () => {
    legacy.showCommunicationUpdates();

    pushCounts(1);
    await delivered(1);
    runRecheck();
    await delivered(2);

    expect(recheckPending()).toBe(false);
    expect(sent).toBe(2);
  });

  it("fetches again after a failed request", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = ["error"];
    specialMessages = [{ id: 1 }];

    pushCounts(1);
    await delivered(1);
    runRecheck();
    await delivered(2);

    expect(outcomes).toEqual(["error", "success"]);
    expect(shownMessageIds()).toEqual(["1"]);
  });

  it("retries a failing delayed read at most twice", async () => {
    legacy.showCommunicationUpdates();

    await failWholeChange(1);

    expect(sent).toBe(4);
  });

  // After an outage the reconnected socket sends the same count again.
  it("starts over on the next counts update after every read of a change failed, even at the same count", async () => {
    legacy.showCommunicationUpdates();
    await failWholeChange(1);
    await failWholeChange(1);
    expect(sent).toBe(8);

    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await delivered(9);
    expect(shownMessageIds()).toEqual(["1"]);
    runRecheck();
    await delivered(10);

    pushCounts(1);
    expect(recheckPending()).toBe(false);
    expect(sent).toBe(10);
  });

  it("starts over once when the same count arrives while the last retry is pending and that retry fails", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = [[], "error", "error"];
    const lastRetry = holdNextReply();
    specialMessages = [{ id: 1 }];

    pushCounts(1);
    await delivered(1);
    runRecheck();
    await delivered(2);
    runRecheck();
    await delivered(3);
    runRecheck();
    await lastRetry.started;
    pushCounts(1);
    expect(sent).toBe(4);
    timeOutOldestRead();
    await delivered(5);
    expect(shownMessageIds()).toEqual(["1"]);
    runRecheck();
    await delivered(6);

    expect(outcomes).toEqual(["success", "error", "error", "timeout", "success", "success"]);
    expect(shownMessageIds()).toEqual(["1"]);
    pushCounts(1);
    expect(recheckPending()).toBe(false);
    expect(sent).toBe(6);
  });

  it("lets only the newest read end a change, so an older failure does not reopen a toast closed afterwards", async () => {
    legacy.showCommunicationUpdates();
    const firstRead = holdNextReply();
    queuedReplies.push("error", "error");
    const lastRetry = holdNextReply();

    pushCounts(1);
    await firstRead.started;
    runRecheck();
    await delivered(1);
    runRecheck();
    await delivered(2);
    runRecheck();
    await lastRetry.started;
    expect(recheckPending()).toBe(false);
    firstRead.release("error");
    await delivered(3);
    lastRetry.release([{ id: 1 }]);
    await delivered(4);
    expect(outcomes).toEqual(["error", "error", "error", "success"]);
    expect(shownMessageIds()).toEqual(["1"]);

    close(1);
    pushCounts(1);
    expect(sent).toBe(4);
    expect(recheckPending()).toBe(false);
    expect(shownMessageIds()).toEqual([]);
  });

  it("keeps a toast closed before every later read of its change failed closed when the same count starts over", async () => {
    legacy.showCommunicationUpdates();
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await delivered(1);
    close(1);
    queuedReplies = ["error", "error", "error"];
    for (let i = 2; i <= 4; i++) {
      runRecheck();
      await delivered(i);
    }
    expect(recheckPending()).toBe(false);

    specialMessages = [{ id: 1 }, { id: 2 }];
    pushCounts(1);
    await delivered(5);

    expect(outcomes.slice(1)).toEqual(["error", "error", "error", "success"]);
    expect(shownMessageIds()).toEqual(["2"]);
  });

  it("times out a stalled read and recovers on the retry", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = [[]];
    const stalled = holdNextReply();
    specialMessages = [{ id: 1 }];

    pushCounts(1);
    await delivered(1);
    runRecheck();
    await stalled.started;
    timeOutOldestRead();
    await delivered(2);
    runRecheck();
    await delivered(3);

    expect(outcomes).toEqual(["success", "timeout", "success"]);
    expect(shownMessageIds()).toEqual(["1"]);
    expect(recheckPending()).toBe(false);
  });

  it("stops after the retries when every read stalls", async () => {
    legacy.showCommunicationUpdates();
    const stalls = [holdNextReply(), holdNextReply(), holdNextReply(), holdNextReply()];

    pushCounts(1);
    for (const [i, stalled] of stalls.entries()) {
      if (i > 0) runRecheck();
      await stalled.started;
      timeOutOldestRead();
      await delivered(i + 1);
    }

    expect(outcomes).toEqual(["timeout", "timeout", "timeout", "timeout"]);
    expect(recheckPending()).toBe(false);
    expect(shownMessageIds()).toEqual([]);
  });

  it("ignores a timeout from a read that a newer read of the same change already answered", async () => {
    legacy.showCommunicationUpdates();
    const stalled = holdNextReply();
    specialMessages = [{ id: 1 }];

    pushCounts(1);
    await stalled.started;
    runRecheck();
    await delivered(1);
    expect(shownMessageIds()).toEqual(["1"]);
    timeOutOldestRead();
    await delivered(2);

    expect(outcomes).toEqual(["success", "timeout"]);
    expect(ajaxFailed).not.toHaveBeenCalled();
    expect(recheckPending()).toBe(false);
    expect(sent).toBe(2);
  });

  it("ignores a failed read once a newer change has started", async () => {
    legacy.showCommunicationUpdates();
    const firstRead = holdNextReply();

    pushCounts(1);
    await firstRead.started;
    pushCounts(0);
    await delivered(1);
    firstRead.release("error");
    await delivered(2);

    expect(outcomes).toEqual(["success", "error"]);
    expect(ajaxFailed).not.toHaveBeenCalled();
    runRecheck();
    await delivered(3);
    expect(recheckPending()).toBe(false);
  });

  it("keeps a toast closed with its close button closed for the rest of the change, and shows new messages", async () => {
    legacy.showCommunicationUpdates();
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await delivered(1);

    close(1);
    expect(shownMessageIds()).toEqual([]);
    queuedReplies = ["error"];
    specialMessages = [{ id: 1 }, { id: 2 }];
    runRecheck();
    await delivered(2);
    runRecheck();
    await delivered(3);
    expect(outcomes).toEqual(["success", "error", "success"]);
    expect(shownMessageIds()).toEqual(["2"]);

    // As before notification counts came from the WebSocket, a new count shows it again.
    pushCounts(2);
    await delivered(4);
    expect(shownMessageIds()).toEqual(["2", "1"]);
  });

  // Creation and dismissal publish the new count before their transactions commit.
  it("shows only the new message when a read that started before a dismissal and a new message returns late", async () => {
    await showFirstMessage();

    const staleRead = holdNextReply();
    specialMessages = [];
    pushCounts(0);
    await staleRead.started;
    dismiss(1);
    await delivered(1);
    expect(shownMessageIds()).toEqual([]);
    const newRead = holdNextReply();
    pushCounts(1);
    await newRead.started;
    staleRead.release([{ id: 1 }]);
    await delivered(2);
    expect(outcomes).toEqual(["success", "success"]);
    expect(shownMessageIds()).toEqual([]);
    specialMessages = [{ id: 2 }];
    newRead.release([{ id: 2 }]);
    await delivered(3);
    expect(shownMessageIds()).toEqual(["2"]);

    runRecheck();
    await delivered(4);
    expect(shownMessageIds()).toEqual(["2"]);
    expect(recheckPending()).toBe(false);
  });

  // Another tab dismisses message 1 and message 2 arrives. The counts are pushed before either commits.
  // Nothing is dismissed here and no later count is pushed.
  it("finds the new message when a stale read finished before the count returned to the shown number", async () => {
    await showFirstMessage();

    queuedReplies = [[{ id: 1 }], [{ id: 1 }]];
    pushCounts(0);
    await delivered(1);
    pushCounts(1);
    await delivered(2);
    specialMessages = [{ id: 2 }];
    runRecheck();
    await delivered(3);

    expect(shownMessageIds()).toEqual(["1", "2"]);
    expect(recheckPending()).toBe(false);
  });

  it("finds the new message when a read fails after the count returned to the shown number", async () => {
    await showFirstMessage();

    const firstRead = holdNextReply();
    queuedReplies.push([{ id: 1 }]);
    pushCounts(0);
    await firstRead.started;
    pushCounts(1);
    firstRead.release("error");
    await settled();
    expect([...outcomes].sort()).toEqual(["error", "success"]);
    specialMessages = [{ id: 2 }];
    runRecheck();
    await settled();

    expect(shownMessageIds()).toEqual(["1", "2"]);
    expect(recheckPending()).toBe(false);
  });

  it("finds the new message when a stale reply arrives after the count returned to the shown number", async () => {
    await showFirstMessage();

    const firstRead = holdNextReply();
    queuedReplies.push([{ id: 1 }]);
    pushCounts(0);
    await firstRead.started;
    pushCounts(1);
    firstRead.release([{ id: 1 }]);
    await settled();
    expect([...outcomes].sort()).toEqual(["success", "success"]);
    specialMessages = [{ id: 2 }];
    runRecheck();
    await settled();

    expect(shownMessageIds()).toEqual(["1", "2"]);
    expect(recheckPending()).toBe(false);
  });

  // Runs after cases that enabled updates: the reset in beforeEach must turn them off again.
  it("does nothing on pages that do not show communication updates", () => {
    specialMessages = [{ id: 1 }];
    pushCounts(1);

    expect(sent).toBe(0);
    expect(recheckPending()).toBe(false);
  });
});
