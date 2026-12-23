import { domReady } from "@/util/domReady";

/**
 * Dispatches `ReactToolbarMounted`, which the legacy jQuery code listens for
 * before attaching handlers to toolbar controls. Call it from the toolbar's
 * `componentDidMount`, once the controls are in the DOM.
 *
 * The listeners are registered in jQuery 2 `$(document).ready` handlers, which
 * have all run by the time `domReady` resolves. Waiting on that native gate
 * rather than `jQuery(fn)` means a throw in an unrelated ready handler cannot
 * suppress the event. A jQuery 3 upgrade makes ready handlers asynchronous and
 * would need this revisited.
 */
export function dispatchToolbarMounted(ready: Promise<void> = domReady): void {
  void ready.then(() => {
    setTimeout(() => {
      window.dispatchEvent(new CustomEvent("ReactToolbarMounted"));
    }, 0);
  });
}
