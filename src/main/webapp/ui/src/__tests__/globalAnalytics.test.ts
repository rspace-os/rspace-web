import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { expect, it, vi } from "vitest";

function loadGlobalJs() {
  const legacyWindow: {
    analytics?: Window["analytics"];
    RS: { trackEvent: (name: string, properties?: object) => void };
  } = {
    RS: { trackEvent: vi.fn() },
  };
  // Ignore unrelated ready/click handlers and jQuery button aliases.
  const jquery = Object.assign(() => ({ click: () => {} }), { fn: {} });
  runInNewContext(readFileSync(resolve(__dirname, "../../../scripts/global.js"), "utf8"), {
    window: legacyWindow,
    $: jquery,
  });
  return legacyWindow;
}

it("queues legacy events until analytics is available, then forwards with default properties", () => {
  const legacyWindow = loadGlobalJs();

  legacyWindow.RS.trackEvent("Before init", { queued: true });
  legacyWindow.RS.trackEvent("Without properties");
  expect(legacyWindow.analytics).toHaveProperty("_queue", [
    ["Before init", { queued: true }],
    ["Without properties", {}],
  ]);

  const track = vi.fn();
  legacyWindow.analytics = { track };
  legacyWindow.RS.trackEvent("After init", { queued: false });
  legacyWindow.RS.trackEvent("Without properties");
  expect(track).toHaveBeenNthCalledWith(1, "After init", { queued: false });
  expect(track).toHaveBeenNthCalledWith(2, "Without properties", {});
});

it("stops queueing legacy events at 100 while analytics is unavailable", () => {
  const legacyWindow = loadGlobalJs();

  for (let i = 0; i < 101; i++) {
    legacyWindow.RS.trackEvent(`Event ${i}`);
  }
  const queue = legacyWindow.analytics && "_queue" in legacyWindow.analytics ? legacyWindow.analytics._queue : [];
  expect(queue).toHaveLength(100);
  expect(queue?.at(-1)).toEqual(["Event 99", {}]);
});
