import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type LegacyGlobals = typeof globalThis & {
  $: { fn: Record<string, unknown> };
  RS: { msg: typeof legacyMsg };
  unescapeMessageContent: () => void;
  renderMessageHtml: (element: Element) => void;
  renderMessageListHtml: () => void;
};

const legacy = globalThis as LegacyGlobals;

function loadScript(path: string) {
  runLegacyScript(readFileSync(resolve(__dirname, "../../../scripts", path), "utf8"));
}

/** Adds a notification the way the page shows it: the stored text, escaped once by the server. */
function addNotification(storedMessage: string) {
  const content = document.createElement("div");
  content.className = "msgContent";
  content.textContent = storedMessage;
  document.getElementById("notificationListContents")?.append(content);
  return content;
}

describe("notification message HTML", () => {
  beforeAll(() => {
    loadScript("bower_components/jquery/dist/jquery.min.js");
    legacy.$.fn.dialog = () => legacy.$;
    legacy.RS = { msg: legacyMsg };
    loadScript("tinymce/tinymce5109/dompurify.min.js");
    loadScript("pages/messaging/notifications.js");
  });

  beforeEach(() => {
    document.body.innerHTML = '<div id="notificationListContents"></div>';
  });

  it("drops markup that runs script", () => {
    const content = addNotification("<img src=x onerror=alert(1)> shared by user1a");

    legacy.unescapeMessageContent();

    expect(content.querySelector("img")).toBeNull();
    expect(content).toHaveTextContent("shared by user1a");
  });

  it("removes attributes a crafted link adds", () => {
    const content = addNotification(
      "<a href='http://x.org/'onmouseover='alert(1)'style='position:fixed;inset:0'' rel='nofollow' class='word-wrap' target='_blank'>http://x.org/</a>",
    );

    legacy.unescapeMessageContent();

    const link = content.querySelector("a");
    expect(link).toHaveAttribute("href", "http://x.org/");
    expect(link).not.toHaveAttribute("onmouseover");
    expect(link).not.toHaveAttribute("style");
    expect(link).not.toHaveAttribute("class");
  });

  it("removes data and aria attributes", () => {
    const content = addNotification(
      '<a data-toggle="modal" data-target="<img src=x onerror=alert(1)>" aria-label="x">Open</a>',
    );

    legacy.unescapeMessageContent();

    const link = content.querySelector("a");
    expect(link).not.toHaveAttribute("data-toggle");
    expect(link).not.toHaveAttribute("data-target");
    expect(link).not.toHaveAttribute("aria-label");
  });

  it("drops javascript links", () => {
    const content = addNotification('<a href="javascript:alert(1)">open</a>');

    legacy.unescapeMessageContent();

    expect(content.querySelector("a")).not.toHaveAttribute("href");
  });

  it("keeps server-built links and line breaks", () => {
    const content = addNotification('Export done<br/><a href="/gallery/item/5" target="_blank">Gallery</a>');

    legacy.unescapeMessageContent();

    expect(content.querySelector("br")).not.toBeNull();
    expect(content.querySelector("a")).toHaveAttribute("href", "/gallery/item/5");
  });

  it("renders a message the same way", () => {
    const message = document.createElement("div");
    message.className = "messageContent";
    message.textContent = "see <a href='http://x.org/' onclick='alert(1)'>http://x.org/</a><script>alert(1)</script>";
    document.body.append(message);

    legacy.renderMessageHtml(message);

    expect(message.querySelector("script")).toBeNull();
    expect(message.querySelector("a")).toHaveAttribute("href", "http://x.org/");
    expect(message.querySelector("a")).not.toHaveAttribute("onclick");
  });

  it("renders every message in a reloaded message list", () => {
    document.body.innerHTML = '<div class="messageList"></div>';
    const messages = ["Hi<br/>there", "<img src=x onerror=alert(1)>"].map((text) => {
      const message = document.createElement("div");
      message.className = "messageContent";
      message.textContent = text;
      document.querySelector(".messageList")?.append(message);
      return message;
    });

    legacy.renderMessageListHtml();

    expect(messages[0].querySelector("br")).not.toBeNull();
    expect(messages[1].querySelector("img")).toBeNull();
  });

  it("shows escaped names as text, even when run twice", () => {
    const content = addNotification("&lt;b&gt;Project&lt;/b&gt; shared by user1a");

    legacy.unescapeMessageContent();
    legacy.unescapeMessageContent();

    expect(content.querySelector("b")).toBeNull();
    expect(content).toHaveTextContent("<b>Project</b> shared by user1a");
  });
});
