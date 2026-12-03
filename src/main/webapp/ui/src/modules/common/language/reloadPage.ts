let reload = () => window.location.reload();

/**
 * Reloads the page so it renders in the saved language. Editors that hold unsaved work ask first through
 * `beforeunload`; if the person stays, the page keeps its language until the next full page load.
 */
export function reloadPage(): void {
  reload();
}

/** Replaces the reload, which a component test cannot perform, and returns a function restoring it. */
export function setPageReload(next: () => void): () => void {
  const previous = reload;
  reload = next;
  return () => {
    reload = previous;
  };
}
