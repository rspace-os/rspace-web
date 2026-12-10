/**
 * Resolves once at `DOMContentLoaded`, or straight away when the document has
 * already finished loading. Unlike the window `load` event, this does not wait
 * for every image on the page.
 *
 * Bundles are module scripts, so they evaluate while `readyState` is still
 * "interactive" and before `DOMContentLoaded` fires. The legacy pages register
 * their jQuery `$(document).ready` handlers from classic scripts during
 * parsing, so jQuery's own `DOMContentLoaded` listener is added first and, in
 * jQuery 2, runs every ready handler synchronously before this promise
 * resolves. A jQuery 3 upgrade would make ready handlers asynchronous and
 * break that ordering.
 *
 * A module first evaluated after `DOMContentLoaded` while `readyState` is still
 * "interactive" (a late dynamic import) never sees that event, so the one-shot
 * `load` listener is the fallback. Whichever fires first resolves the promise.
 */
export function createDomReady(doc: Document = document, win: Window = window): Promise<void> {
  if (doc.readyState === "complete") return Promise.resolve();
  return new Promise((resolve) => {
    const ready = () => {
      doc.removeEventListener("DOMContentLoaded", ready);
      win.removeEventListener("load", ready);
      resolve();
    };
    doc.addEventListener("DOMContentLoaded", ready);
    win.addEventListener("load", ready);
  });
}

export const domReady: Promise<void> = createDomReady();

/**
 * Runs `callback` once the DOM is ready (see {@link createDomReady}). A throw
 * is reported like any other uncaught error rather than as an unhandled
 * rejection.
 */
export function onDomReady(callback: () => void, ready: Promise<void> = domReady): void {
  ready.then(callback).catch((error: unknown) => {
    reportError(error);
  });
}
