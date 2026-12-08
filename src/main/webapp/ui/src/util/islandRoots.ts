import { createRoot, type Root } from "react-dom/client";

/*
 * React islands on legacy pages are rendered into HTML that jQuery later
 * replaces or removes without unmounting the React tree. A detached tree stays
 * alive through its subscriptions (each root's `useTranslation` subscribes to
 * the global i18next instance), so its DOM, listeners and state are never
 * released. Islands get their roots here, and one observer on the whole page
 * unmounts every root whose container has left the document.
 */
const roots = new Map<Element, Root>();
let observer: MutationObserver | null = null;

/**
 * Unmount and forget every root whose container is no longer in the document.
 */
export function unmountDetachedIslands(): void {
  roots.forEach((root, container) => {
    if (!container.isConnected) {
      root.unmount();
      roots.delete(container);
    }
  });
}

function startObserving(): void {
  if (observer) return;
  // Observer callbacks run as microtasks after the mutating script has
  // finished, never inside a React render, so unmounting here is safe. A
  // container moved within one task is connected again by then and is kept.
  observer = new MutationObserver((records) => {
    if (records.some((record) => record.removedNodes.length > 0)) {
      unmountDetachedIslands();
    }
  });
  observer.observe(document.documentElement, { childList: true, subtree: true });
}

/**
 * Return the React root for an island container, creating it on first use.
 *
 * Pass only containers that are in the document: a root created on a detached
 * container is unmounted by the next removal anywhere in the page.
 */
export function getIslandRoot(container: Element): Root {
  startObserving();
  const existingRoot = roots.get(container);
  if (existingRoot) {
    return existingRoot;
  }

  const root = createRoot(container);
  roots.set(container, root);
  return root;
}

/** Whether `container` currently has a root created by `getIslandRoot` that has not been unmounted. */
export function hasIslandRoot(container: Element): boolean {
  return roots.has(container);
}
