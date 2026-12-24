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
  _displayedSpecialMessagesCount: number;
  SPECIAL_MESSAGES_RECHECK_DELAY_MS: number;
};

const legacy = globalThis as LegacyGlobals;
const TEMPLATES =
  '<div id="REQUEST_SHARE_RECORD-template"><form class="specialMsgUpdate"><input name="messageOrRequestId" value="{{id}}"></form></div>';
const RECHECK_DELAY_MS = 50;

type SpecialMessages = Array<{ id: number }>;
/** What the server lists once the queued replies are used up. */
let specialMessages: SpecialMessages = [];
/** Replies given first, in order: a list, "error" for a failed request, or a reply the test releases later. */
let queuedReplies: Array<SpecialMessages | "error" | Promise<SpecialMessages>> = [];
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

/** Queues a reply that is sent only when the test calls the returned function with the list to send. */
function holdNextReply(): (messages: SpecialMessages) => void {
  let release: (messages: SpecialMessages) => void = () => {};
  queuedReplies.push(new Promise((resolve) => (release = resolve)));
  return (messages) => release(messages);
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
    legacy.$.fn.toastmessage = (_command: string, options: { text: string }) =>
      legacy.$(".toast-container").append(`<div class="toast-item">${options.text}</div>`);
  });

  beforeEach(async () => {
    document.body.innerHTML = '<div class="toast-container"></div>';
    specialMessages = [];
    queuedReplies = [];
    server.use(
      http.get("/scripts/templates/specialMessages.html", () => HttpResponse.html(TEMPLATES)),
      http.get("/dashboard/ajax/specialMessages", () => {
        specialMessageRequests++;
        const reply = queuedReplies.shift() ?? specialMessages;
        if (reply === "error") return new HttpResponse(null, { status: 500 });
        const toJson = (messages: SpecialMessages) =>
          HttpResponse.json({ data: messages.map((m) => ({ ...m, messageType: "REQUEST_SHARE_RECORD" })) });
        return reply instanceof Promise ? reply.then(toJson) : toJson(reply);
      }),
      http.post("/dashboard/ajax/messageStatus", () => HttpResponse.json({ data: true })),
    );
    // The script keeps its state between tests: start each one with nothing pushed or shown.
    pushCounts(0);
    await vi.waitFor(() => expect(legacy._displayedSpecialMessagesCount).toBe(0));
    legacy._showCommunicationUpdates = false;
    specialMessageRequests = 0;
  });

  it("shows each special message once, including a new one after the count returns to its old value", async () => {
    legacy.showCommunicationUpdates();

    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));
    pushCounts(1);

    specialMessages = [];
    pushCounts(0);
    await vi.waitFor(() => expect(legacy._displayedSpecialMessagesCount).toBe(0));
    specialMessages = [{ id: 2 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1", "2"]));

    expect(specialMessageRequests).toBe(3);
  });

  // The count is pushed before the sender's transaction commits, so the first fetch can miss the message.
  it("fetches again when the list does not yet hold a message the count includes", async () => {
    legacy.showCommunicationUpdates();
    queuedReplies = [[]];
    specialMessages = [{ id: 1 }];

    pushCounts(1);

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));
    await pause(RECHECK_DELAY_MS * 4);
    expect(shownMessageIds()).toEqual(["1"]);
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

  it("gives up after two more fetches when the list and the count stay apart", async () => {
    legacy.showCommunicationUpdates();

    pushCounts(1);

    await vi.waitFor(() => expect(specialMessageRequests).toBe(3));
    await pause(RECHECK_DELAY_MS * 4);
    expect(specialMessageRequests).toBe(3);
  });

  // Creation and dismissal publish the new count before their transactions commit.
  it("shows only the new message when a read that started before a dismissal and a new message returns late", async () => {
    legacy.showCommunicationUpdates();
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));

    const answerStaleRead = holdNextReply();
    pushCounts(0);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(2));
    dismiss(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual([]));
    const answerNewRead = holdNextReply();
    pushCounts(1);
    answerStaleRead([{ id: 1 }]);
    await pause(RECHECK_DELAY_MS);
    answerNewRead([{ id: 2 }]);
    specialMessages = [{ id: 2 }];

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["2"]));
    await pause(RECHECK_DELAY_MS * 4);
    expect(shownMessageIds()).toEqual(["2"]);
    expect(specialMessageRequests).toBe(3);
  });

  it("reads again when the count changed during a read, even if the old list has the expected length", async () => {
    legacy.showCommunicationUpdates();
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["1"]));

    const answerStaleRead = holdNextReply();
    pushCounts(0);
    await vi.waitFor(() => expect(specialMessageRequests).toBe(2));
    pushCounts(1);
    answerStaleRead([{ id: 1 }]);
    await pause(RECHECK_DELAY_MS / 5);
    specialMessages = [{ id: 2 }];
    dismiss(1);

    await vi.waitFor(() => expect(shownMessageIds()).toEqual(["2"]));
    await pause(RECHECK_DELAY_MS * 4);
    expect(shownMessageIds()).toEqual(["2"]);
    expect(specialMessageRequests).toBe(3);
  });

  // Runs after cases that enabled updates: the reset in beforeEach must turn them off again.
  it("does nothing on pages that do not show communication updates", async () => {
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await pause(RECHECK_DELAY_MS * 4);

    expect(specialMessageRequests).toBe(0);
  });
});
