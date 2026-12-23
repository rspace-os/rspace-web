import { describe, expect, test, vi } from "vitest";
import { createDomReady, onDomReady } from "../domReady";

function fakePage(readyState: DocumentReadyState) {
  const doc = Object.assign(new EventTarget(), { readyState });
  const win = new EventTarget();
  return {
    doc: doc as unknown as Document,
    win: win as unknown as Window,
    fire: (target: "doc" | "win", type: string) => (target === "doc" ? doc : win).dispatchEvent(new Event(type)),
  };
}

const flush = () => new Promise((resolve) => setTimeout(resolve, 0));

describe("createDomReady", () => {
  test.each([
    [
      "DOMContentLoaded then load",
      [
        ["doc", "DOMContentLoaded"],
        ["win", "load"],
      ],
    ],
    [
      "load then DOMContentLoaded",
      [
        ["win", "load"],
        ["doc", "DOMContentLoaded"],
      ],
    ],
  ] as const)("runs the callback once when events fire as %s", async (_, events) => {
    const page = fakePage("interactive");
    const callback = vi.fn();
    onDomReady(callback, createDomReady(page.doc, page.win));

    await flush();
    expect(callback).not.toHaveBeenCalled();

    page.fire(events[0][0], events[0][1]);
    await flush();
    expect(callback).toHaveBeenCalledTimes(1);

    page.fire(events[1][0], events[1][1]);
    await flush();
    expect(callback).toHaveBeenCalledTimes(1);
  });

  test("falls back to load when evaluated after DOMContentLoaded while still interactive", async () => {
    const page = fakePage("interactive");
    const callback = vi.fn();
    onDomReady(callback, createDomReady(page.doc, page.win));

    await flush();
    expect(callback).not.toHaveBeenCalled();

    page.fire("win", "load");
    await flush();
    expect(callback).toHaveBeenCalledTimes(1);
  });

  test("resolves without any event when the document is already complete", async () => {
    const page = fakePage("complete");
    const callback = vi.fn();
    onDomReady(callback, createDomReady(page.doc, page.win));

    await flush();
    expect(callback).toHaveBeenCalledTimes(1);
  });
});
