import "@/__tests__/__mocks__/matchMedia";
import { waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";

/*
 * Simulates a bundle first evaluated after DOMContentLoaded while readyState is
 * still "interactive": only the window load event is left to fire.
 */
const latePage = vi.hoisted(() => ({
  doc: Object.assign(new EventTarget(), { readyState: "interactive" }),
  win: new EventTarget(),
}));

vi.mock("@/util/domReady", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/util/domReady")>();
  const domReady = actual.createDomReady(latePage.doc as unknown as Document, latePage.win as unknown as Window);
  return {
    ...actual,
    domReady,
    onDomReady: (callback: () => void, ready: Promise<void> = domReady) => actual.onDomReady(callback, ready),
  };
});

describe("Notebook toolbar entrypoint", () => {
  beforeEach(() => {
    server.use(
      http.get("/dashboard/ajax/poll", () =>
        HttpResponse.json({ data: { notificationCount: 0, messageCount: 0, specialMessageCount: 0 } }),
      ),
      http.get("/userform/ajax/inventoryOauthToken", () => HttpResponse.json({ data: "test-token" })),
      ...appShellHandlers(),
    );
  });

  test("dispatches ReactToolbarMounted once, after DOM ready and the toolbar controls exist", async () => {
    const container = document.createElement("div");
    container.id = "toolbar2";
    document.body.appendChild(container);

    // Mirrors journal.js, whose entry actions wait on reactToolbarHasRendered.
    const witnessButtonPresentAtEachEvent: Array<boolean> = [];
    window.addEventListener("ReactToolbarMounted", () => {
      witnessButtonPresentAtEachEvent.push(document.querySelector("#witnessDocument") !== null);
    });

    await import("../Notebook/NotebookToolbarEntrypoint");
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(container).toBeEmptyDOMElement();
    expect(witnessButtonPresentAtEachEvent).toHaveLength(0);

    latePage.win.dispatchEvent(new Event("load"));

    await waitFor(() => {
      expect(witnessButtonPresentAtEachEvent).toHaveLength(1);
    });
    expect(witnessButtonPresentAtEachEvent).toEqual([true]);

    latePage.win.dispatchEvent(new Event("load"));
    latePage.doc.dispatchEvent(new Event("DOMContentLoaded"));
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(witnessButtonPresentAtEachEvent).toHaveLength(1);
  });
});
