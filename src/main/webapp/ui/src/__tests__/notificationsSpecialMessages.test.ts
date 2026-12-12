import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { HttpResponse, http } from "msw";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";
import { NOTIFICATION_COUNTS_EVENT } from "@/hooks/websockets/notificationCounts";

type JQuery = ((target: unknown) => { append: (html: unknown) => unknown }) & {
  fn: Record<string, unknown>;
};
type LegacyGlobals = typeof globalThis & {
  $: JQuery;
  Mustache: { render: (template: string, view: { id: number }) => string };
  RS: { msg: (key: string) => string; ajaxFailed: () => void };
  showCommunicationUpdates: () => void;
  _displayedSpecialMessagesCount: number;
  SPECIAL_MESSAGES_RECHECK_DELAY_MS: number;
};

const legacy = globalThis as LegacyGlobals;
const TEMPLATES = '<div id="REQUEST_SHARE_RECORD-template"><input name="messageOrRequestId" value="{{id}}"></div>';
const RECHECK_DELAY_MS = 50;

type SpecialMessages = Array<{ id: number }>;
/** What the server lists once the queued replies are used up. */
let specialMessages: SpecialMessages = [];
/** Replies given first, in order: a list, or "error" for a failed request. */
let queuedReplies: Array<SpecialMessages | "error"> = [];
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

describe("special messages from notification counts", () => {
  beforeAll(() => {
    loadScript("bower_components/jquery/dist/jquery.min.js");
    // The listing dialogs set up at ready are not under test.
    const ready = legacy.$.fn.ready;
    legacy.$.fn.ready = () => legacy.$;
    loadScript("pages/messaging/notifications.js");
    legacy.$.fn.ready = ready;
    legacy.SPECIAL_MESSAGES_RECHECK_DELAY_MS = RECHECK_DELAY_MS;
    legacy.Mustache = { render: (template, view) => template.replace("{{id}}", String(view.id)) };
    legacy.RS = { msg: (key) => key, ajaxFailed: vi.fn() };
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
        return HttpResponse.json({ data: reply.map((m) => ({ ...m, messageType: "REQUEST_SHARE_RECORD" })) });
      }),
    );
    // The script keeps its state between tests: start each one with nothing pushed or shown.
    pushCounts(0);
    await vi.waitFor(() => expect(legacy._displayedSpecialMessagesCount).toBe(0));
    specialMessageRequests = 0;
  });

  it("does nothing on pages that do not show communication updates", async () => {
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await pause(RECHECK_DELAY_MS * 4);

    expect(specialMessageRequests).toBe(0);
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
});
