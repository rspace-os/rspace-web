import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import createDOMPurify from "dompurify";
import { JSDOM } from "jsdom";
import { describe, expect, it, vi } from "vitest";

const JQUERY_SOURCE = readFileSync(
  resolve(__dirname, "../../../scripts/bower_components/jquery/dist/jquery.js"),
  "utf8",
);
const NOTIFICATIONS_SOURCE = readFileSync(
  resolve(__dirname, "../../../scripts/pages/messaging/notifications.js"),
  "utf8",
);

function loadNotificationClient(markup: string) {
  const dom = new JSDOM(markup);
  runInNewContext(JQUERY_SOURCE, { window: dom.window, document: dom.window.document });

  const jquery = (dom.window as unknown as { jQuery: JQueryStatic }).jQuery;
  const domPurify = createDOMPurify(dom.window as unknown as Parameters<typeof createDOMPurify>[0]);
  const sanitize = vi.spyOn(domPurify, "sanitize");
  const clientContext: Record<string, unknown> = {
    document: dom.window.document,
    $: (selector: string | Document | Element) =>
      selector === dom.window.document ? { ready: () => undefined } : jquery(selector as never),
    DOMPurify: domPurify,
  };

  runInNewContext(NOTIFICATIONS_SOURCE, clientContext);

  return {
    dom,
    sanitize,
    unescapeMessageContent: clientContext.unescapeMessageContent as () => void,
  };
}

describe("notification message rendering", () => {
  it("keeps booking links and escaped instrument markup as text across repeated rendering", () => {
    const instrumentName = '<img src=x onerror="alert(1)">';
    const { dom, sanitize, unescapeMessageContent } = loadNotificationClient(
      `<div id="notificationListContents">
        <div class="msgContent bookingNotificationMessage">
          <a href="/booking/calendar/bookings/42">Booking 42</a> for <a href="/booking/bookable-items/IN4">&lt;img src=x onerror=&quot;alert(1)&quot;&gt;</a>
        </div>
        <div class="msgContent" id="legacyNotification">&lt;strong&gt;Legacy notification&lt;/strong&gt;</div>
      </div>`,
    );

    try {
      unescapeMessageContent();
      unescapeMessageContent();

      const bookingMessage = dom.window.document.querySelector(".bookingNotificationMessage");
      expect(bookingMessage?.querySelector("a")).toHaveAttribute("href", "/booking/calendar/bookings/42");
      expect(bookingMessage?.querySelectorAll("a")[1]).toHaveAttribute("href", "/booking/bookable-items/IN4");
      expect(bookingMessage?.querySelector("img")).toBeNull();
      expect(bookingMessage?.textContent?.trim()).toBe(`Booking 42 for ${instrumentName}`);
      expect(sanitize.mock.calls.map(([html]) => html)).toEqual(["<strong>Legacy notification</strong>"]);
      expect(dom.window.document.querySelector("#legacyNotification")?.innerHTML).toBe(
        "<strong>Legacy notification</strong>",
      );
    } finally {
      dom.window.close();
    }
  });
});
