import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { HttpResponse, http } from "msw";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";
import { NOTIFICATION_COUNTS_EVENT } from "@/hooks/websockets/notificationCounts";

type JQuery = ((target: unknown) => { append: (html: unknown) => unknown }) & {
  fn: Record<string, unknown> & { ready: (callback: (jq: JQuery) => void) => unknown };
};
type LegacyGlobals = typeof globalThis & {
  $: JQuery;
  Mustache: { render: (template: string, view: { id: number }) => string };
  RS: { msg: (key: string) => string; ajaxFailed: () => void; defaultConfirm: () => void };
  showCommunicationUpdates: () => void;
  _showCommunicationUpdates: boolean;
  _specialMessagesEpoch: number;
  _specialMessagesTimer: ReturnType<typeof setTimeout> | null;
  SPECIAL_MESSAGES_RECHECK_DELAY_MS: number;
  SPECIAL_MESSAGES_TIMEOUT_MS: number;
};

const legacy = globalThis as LegacyGlobals;
const TEMPLATES =
  '<div id="REQUEST_SHARE_RECORD-template"><form class="specialMsgUpdate"><input name="messageOrRequestId" value="{{id}}"></form></div>';
const RECHECK_DELAY_MS = 100;
const TIMEOUT_MS = 30;

type SpecialMessages = Array<{ id: number }>;
type Reply = SpecialMessages | "error";
/** What the server lists once the queued replies are used up. */
let specialMessages: SpecialMessages = [];
/** Replies given first, in order: a list, "error" for a failed request, or a reply the test releases later. */
let queuedReplies: Array<Reply | Promise<Reply>> = [];
let specialMessageRequests = 0;

function loadScript(path: string) {
  runLegacyScript(readFileSync(resolve(__dirname, "../../../scripts", path), "utf8"));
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

const pause = (ms: number) => new Promise((done) => setTimeout(done, ms));

/** Queues a reply that is sent only when the test calls the returned function with the reply to send. */
function holdNextReply(): (reply: Reply) => void {
  let release: (reply: Reply) => void = () => {};
  queuedReplies.push(new Promise((resolve) => (release = resolve)));
  return (reply) => release(reply);
}

/** Queues a reply that is never sent. */
function stallNextReply() {
  queuedReplies.push(new Promise(() => {}));
}

/** Clicks the dismiss button of a shown special message; the dismissal request succeeds. */
function dismiss(id: number) {
  const form = document.querySelector(`.toast-container input[value='${id}']`)?.closest("form");
  if (!form) throw new Error(`no toast for special message ${id}`);
  form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
}

describe("special messages from notification counts", () => {
  beforeAll(() => {
    loadScript("bower_components/jquery/dist/jquery.min.js");
    legacy.Mustache = { render: (template, view) => template.replace("{{id}}", String(view.id)) };
    legacy.RS = { msg: (key) => key, ajaxFailed: vi.fn(), defaultConfirm: vi.fn() };
    // Run the script's ready handler now; the listing dialog it sets up is not under test.
    const ready = legacy.$.fn.ready;
    legacy.$.fn.ready = (callback) => callback(legacy.$);
    legacy.$.fn.dialog = () => legacy.$;
    loadScript("pages/messaging/notifications.js");
    legacy.$.fn.ready = ready;
    legacy.SPECIAL_MESSAGES_RECHECK_DELAY_MS = RECHECK_DELAY_MS;
    legacy.SPECIAL_MESSAGES_TIMEOUT_MS = TIMEOUT_MS;
    legacy.$.fn.toastmessage = (_command: string, options: { text: string }) =>
      legacy.$(".toast-container").append(`<div class="toast-item">${options.text}</div>`);
  });

  beforeEach(() => {
    document.body.innerHTML = '<div class="toast-container"></div>';
    specialMessages = [];
    queuedReplies = [];
    server.use(
      http.get("/scripts/templates/specialMessages.html", () => HttpResponse.html(TEMPLATES)),
      http.get("/dashboard/ajax/specialMessages", () => {
        specialMessageRequests++;
        const reply = queuedReplies.shift() ?? specialMessages;
        const respond = (sent: Reply) =>
          sent === "error"
            ? new HttpResponse(null, { status: 500 })
            : HttpResponse.json({ data: sent.map((m) => ({ ...m, messageType: "REQUEST_SHARE_RECORD" })) });
        return reply instanceof Promise ? reply.then(respond) : respond(reply);
      }),
      http.post("/dashboard/ajax/messageStatus", () => HttpResponse.json({ data: true })),
    );
    // The script keeps its state between tests: start each one with nothing pushed, pending or shown.
    legacy._showCommunicationUpdates = false;
    pushCounts(0);
    if (legacy._specialMessagesTimer !== null) clearTimeout(legacy._specialMessagesTimer);
    legacy._specialMessagesTimer = null;
    legacy._specialMessagesEpoch++;
    specialMessageRequests = 0;
  });

  /** Shows special message 1 and waits out the delayed read, so it cannot take a later reply. */
  async function showFirstMessage() {
    legacy.showCommunicationUpdates();
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));
    await pause(RECHECK_DELAY_MS * 1.5);
    specialMessageRequests = 0;
  }

  it("shows each special message once, including a new one after the count returns to its old value", async () => {
    legacy.showCommunicationUpdates();

    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));
    pushCounts(1);

    specialMessages = [];
    pushCounts(0);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(2));
    specialMessages = [{ id: 2 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1", "2"]));

    await pause(RECHECK_DELAY_MS * 3);
    expect(shownMessageIds()).toEqual(["1", "2"]);
    // Each of the three changes reads at most twice.
    expect(specialMessageRequests).toBeLessThanOrEqual(6);
  });

  // The count is pushed before the sender's transaction commits, so the first fetch can miss the message.
  it("reads again after a delay, which finds a message the first read missed", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = [[]];
    specialMessages = [{ id: 1 }];

    pushCounts(1);

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));
    await pause(RECHECK_DELAY_MS * 3);
    expect(shownMessageIds()).toEqual(["1"]);
    expect(specialMessageRequests).toBe(2);
  });

  it("reads twice per change and then stops, even when the list and the count stay apart", async () => {
    legacy.showCommunicationUpdates();

    pushCounts(1);

    await vi.waitFor(() => expect(specialMessageRequests).toBe(2));
    await pause(RECHECK_DELAY_MS * 3);
    expect(specialMessageRequests).toBe(2);
  });

  it("fetches again after a failed request", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = ["error"];
    specialMessages = [{ id: 1 }];

    pushCounts(1);

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));
    expect(specialMessageRequests).toBe(2);
  });

  it("retries a failing delayed read at most twice", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = ["error", "error", "error", "error", "error"];

    pushCounts(1);

    await vi.waitFor(() => expect(specialMessageRequests).toBe(4), { timeout: RECHECK_DELAY_MS * 6 });
    await pause(RECHECK_DELAY_MS * 3);
    expect(specialMessageRequests).toBe(4);
  });

  it("times out a stalled read and recovers on the retry", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = [[]];
    stallNextReply();
    specialMessages = [{ id: 1 }];

    pushCounts(1);

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]), { timeout: RECHECK_DELAY_MS * 5 });
    expect(specialMessageRequests).toBe(3);
  });

  it("stops after the retries when every read stalls", async () => {
    legacy.showCommunicationUpdates();
    for (let i = 0; i < 5; i++) stallNextReply();

    pushCounts(1);

    await vi.waitFor(() => expect(specialMessageRequests).toBe(4), { timeout: RECHECK_DELAY_MS * 6 });
    await pause(RECHECK_DELAY_MS * 3);
    expect(specialMessageRequests).toBe(4);
    expect(shownMessageIds()).toEqual([]);
  });

  // Creation and dismissal publish the new count before their transactions commit.
  it("shows only the new message when a read that started before a dismissal and a new message returns late", async () => {
    await showFirstMessage();

    const answerStaleRead = holdNextReply();
    specialMessages = [];
    pushCounts(0);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(1));
    dismiss(1);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(2));
    expect(shownMessageIds()).toEqual([]);
    const answerNewRead = holdNextReply();
    pushCounts(1);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(3));
    answerStaleRead([{ id: 1 }]);
    await pause(RECHECK_DELAY_MS / 5);
    specialMessages = [{ id: 2 }];
    answerNewRead([{ id: 2 }]);

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["2"]));
    await pause(RECHECK_DELAY_MS * 3);
    expect(shownMessageIds()).toEqual(["2"]);
    expect(specialMessageRequests).toBe(4);
  });

  // Another tab dismisses message 1 and message 2 arrives. The counts are pushed before either commits.
  // Nothing is dismissed here and no later count is pushed.
  it("finds the new message when a stale read finished before the count returned to the shown number", async () => {
    await showFirstMessage();

    queuedReplies = [[{ id: 1 }], [{ id: 1 }]];
    pushCounts(0);
    await vi.waitFor(() => expect(queuedReplies).toHaveLength(1));
    await pause(RECHECK_DELAY_MS / 5);
    pushCounts(1);
    await pause(RECHECK_DELAY_MS / 5);
    specialMessages = [{ id: 2 }];

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1", "2"]));
    await pause(RECHECK_DELAY_MS * 3);
    expect(shownMessageIds()).toEqual(["1", "2"]);
  });

  it("finds the new message when a read fails after the count returned to the shown number", async () => {
    await showFirstMessage();

    const answerFirstRead = holdNextReply();
    queuedReplies.push([{ id: 1 }]);
    pushCounts(0);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(1));
    pushCounts(1);
    await pause(RECHECK_DELAY_MS / 5);
    answerFirstRead("error");
    specialMessages = [{ id: 2 }];

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1", "2"]));
    await pause(RECHECK_DELAY_MS * 3);
    expect(shownMessageIds()).toEqual(["1", "2"]);
  });

  it("finds the new message when a stale reply arrives after the count returned to the shown number", async () => {
    await showFirstMessage();

    const answerFirstRead = holdNextReply();
    queuedReplies.push([{ id: 1 }]);
    pushCounts(0);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(1));
    pushCounts(1);
    await pause(RECHECK_DELAY_MS / 5);
    answerFirstRead([{ id: 1 }]);
    specialMessages = [{ id: 2 }];

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1", "2"]));
    await pause(RECHECK_DELAY_MS * 3);
    expect(shownMessageIds()).toEqual(["1", "2"]);
  });

  // Runs after cases that enabled updates: the reset in beforeEach must turn them off again.
  it("does nothing on pages that do not show communication updates", async () => {
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await pause(RECHECK_DELAY_MS * 3);

    expect(specialMessageRequests).toBe(0);
  });
});
