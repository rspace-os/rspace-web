import "@/__tests__/__mocks__/matchMedia";
import { waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";
import i18n from "@/modules/common/i18n";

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

/*
 * The suite runs i18next in cimode, where every namespace counts as loaded, so
 * the toolbar would never suspend. Holding back each namespace and the
 * initialised flag lets the test see what the mount waits for.
 */
function holdTranslations() {
  const pending = new Map<string, () => void>();
  const loads = new Map<string, Promise<void>>();
  const load = (namespace: string) => {
    let promise = loads.get(namespace);
    if (!promise) {
      promise = new Promise<void>((resolve) => pending.set(namespace, resolve));
      loads.set(namespace, promise);
    }
    return promise;
  };
  vi.spyOn(i18n, "loadNamespaces").mockImplementation((namespaces) =>
    Promise.all([namespaces].flat().map(load)).then(() => {}),
  );
  i18n.isInitialized = false;
  return {
    initialise: () => {
      i18n.isInitialized = true;
      i18n.emit("initialized", i18n.options);
    },
    loadNamespace: (namespace: string) => pending.get(namespace)?.(),
  };
}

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

  afterEach(() => {
    i18n.isInitialized = true;
    vi.restoreAllMocks();
  });

  test("mounts once, after DOM ready, i18next initialisation and its namespaces, then dispatches ReactToolbarMounted once", async () => {
    const container = document.createElement("div");
    container.id = "toolbar2";
    document.body.appendChild(container);
    const translations = holdTranslations();
    const settle = () => new Promise((resolve) => setTimeout(resolve, 50));

    // Mirrors journal.js, whose entry actions wait on reactToolbarHasRendered.
    const witnessButtonPresentAtEachEvent: Array<boolean> = [];
    window.addEventListener("ReactToolbarMounted", () => {
      witnessButtonPresentAtEachEvent.push(document.querySelector("#witnessDocument") !== null);
    });

    await import("../Notebook/NotebookToolbarEntrypoint");
    await settle();
    expect(container).toBeEmptyDOMElement();

    latePage.win.dispatchEvent(new Event("load"));
    await settle();
    expect(container).toBeEmptyDOMElement();

    translations.initialise();
    translations.loadNamespace("common");
    await settle();
    // Empty rather than the Skeleton: the root is not created until the gate opens.
    expect(container).toBeEmptyDOMElement();
    expect(witnessButtonPresentAtEachEvent).toHaveLength(0);

    translations.loadNamespace("workspace");
    await waitFor(() => {
      expect(witnessButtonPresentAtEachEvent).toHaveLength(1);
    });
    expect(witnessButtonPresentAtEachEvent).toEqual([true]);

    latePage.win.dispatchEvent(new Event("load"));
    latePage.doc.dispatchEvent(new Event("DOMContentLoaded"));
    await settle();
    expect(witnessButtonPresentAtEachEvent).toHaveLength(1);
  });
});
