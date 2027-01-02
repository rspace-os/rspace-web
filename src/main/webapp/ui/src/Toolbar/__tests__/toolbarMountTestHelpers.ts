import { vi } from "vitest";
import i18n from "@/modules/common/i18n";
import type * as DomReadyModule from "@/util/domReady";

/*
 * Simulates a bundle first evaluated after DOMContentLoaded while readyState is
 * still "interactive": only the window load event is left to fire.
 */
export const latePage = {
  doc: Object.assign(new EventTarget(), { readyState: "interactive" }),
  win: new EventTarget(),
};

/**
 * Factory for `vi.mock("@/util/domReady", ...)` that makes the shared
 * `domReady` promise wait on `latePage`.
 */
export async function lateDomReadyModule(importOriginal: () => Promise<typeof DomReadyModule>) {
  const actual = await importOriginal();
  const domReady = actual.createDomReady(latePage.doc as unknown as Document, latePage.win as unknown as Window);
  return {
    ...actual,
    domReady,
    onDomReady: (callback: () => void, ready: Promise<void> = domReady) => actual.onDomReady(callback, ready),
  };
}

/*
 * The suite runs i18next in cimode, where every namespace counts as loaded, so
 * a toolbar would never suspend. Holding back each namespace and the
 * initialised flag lets a test see what the mount waits for.
 */
export function holdTranslations() {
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

export const settle = () => new Promise((resolve) => setTimeout(resolve, 50));

/**
 * Adds the `#toolbar2` mount container and counts `ReactToolbarMounted`
 * events; `cleanup` removes both.
 */
export function mountToolbarContainer(onMounted: () => void = () => {}) {
  const container = document.createElement("div");
  container.id = "toolbar2";
  document.body.appendChild(container);
  const events: Array<true> = [];
  const listener = () => {
    events.push(true);
    onMounted();
  };
  window.addEventListener("ReactToolbarMounted", listener);
  return {
    container,
    mountedEventCount: () => events.length,
    cleanup: () => {
      window.removeEventListener("ReactToolbarMounted", listener);
      container.remove();
    },
  };
}
