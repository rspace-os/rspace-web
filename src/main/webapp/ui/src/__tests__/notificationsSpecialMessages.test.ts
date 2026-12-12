import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { HttpResponse, http } from "msw";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";
import { NOTIFICATION_COUNTS_EVENT } from "@/hooks/websockets/notificationCounts";

type JQuery = ((target: unknown) => { append: (html: unknown) => unknown }) & {
  fn: Record<string, unknown>;
};
type LegacyGlobals = typeof globalThis & {
  $: JQuery;
  Mustache: { render: (template: string, view: { id: number }) => string };
  showCommunicationUpdates: () => void;
};

const legacy = globalThis as LegacyGlobals;
const TEMPLATES = '<div id="REQUEST_SHARE_RECORD-template"><input name="messageOrRequestId" value="{{id}}"></div>';

let specialMessages: Array<{ id: number }> = [];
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

const settled = () => new Promise((done) => setTimeout(done, 20));

describe("special messages from notification counts", () => {
  beforeAll(() => {
    loadScript("bower_components/jquery/dist/jquery.min.js");
    // The listing dialogs set up at ready are not under test.
    const ready = legacy.$.fn.ready;
    legacy.$.fn.ready = () => legacy.$;
    loadScript("pages/messaging/notifications.js");
    legacy.$.fn.ready = ready;
    legacy.Mustache = { render: (template, view) => template.replace("{{id}}", String(view.id)) };
    legacy.$.fn.toastmessage = (_command: string, options: { text: string }) =>
      legacy.$(".toast-container").append(`<div class="toast-item">${options.text}</div>`);
  });

  beforeEach(() => {
    document.body.innerHTML = '<div class="toast-container"></div>';
    specialMessages = [];
    specialMessageRequests = 0;
    server.use(
      http.get("/scripts/templates/specialMessages.html", () => HttpResponse.html(TEMPLATES)),
      http.get("/dashboard/ajax/specialMessages", () => {
        specialMessageRequests++;
        return HttpResponse.json({
          data: specialMessages.map((m) => ({ ...m, messageType: "REQUEST_SHARE_RECORD" })),
        });
      }),
    );
  });

  it("does nothing on pages that do not show communication updates", async () => {
    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await settled();

    expect(specialMessageRequests).toBe(0);
  });

  it("shows each special message once, including a new one after the count returns to its old value", async () => {
    // The previous test left a pushed count of 1 behind.
    pushCounts(0);
    legacy.showCommunicationUpdates();

    specialMessages = [{ id: 1 }];
    pushCounts(1);
    await settled();
    pushCounts(1);
    await settled();
    expect(shownMessageIds()).toEqual(["1"]);

    specialMessages = [];
    pushCounts(0);
    await settled();
    specialMessages = [{ id: 2 }];
    pushCounts(1);
    await settled();

    expect(shownMessageIds()).toEqual(["1", "2"]);
    expect(specialMessageRequests).toBe(3);
  });
});
