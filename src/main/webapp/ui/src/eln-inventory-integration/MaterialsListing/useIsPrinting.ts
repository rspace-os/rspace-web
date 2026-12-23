import { useEffect, useState } from "react";
import { flushSync } from "react-dom";

const printMediaQuery = (): MediaQueryList | undefined => window.matchMedia?.("print");

/**
 * Whether the page is being printed, so print-only content can stay unmounted
 * the rest of the time.
 *
 * The browser lays out the print document straight after dispatching
 * `beforeprint`, so the state change is committed with `flushSync`; a normal
 * update would render after the snapshot and the printout would miss it.
 * `flushSync` must not run inside a React render or effect. Printing starts
 * from click handlers and plain DOM handlers (the toolbar's PrintButton and
 * the legacy editor's print action), which call `window.print()` and get
 * `beforeprint` synchronously from it, so that is safe.
 *
 * The `print` media query covers print-media emulation (DevTools, browser
 * tests, some PDF tooling), which changes the media without the events. When
 * it turns on, the update is flushed for the same reason; media query
 * listeners run from the browser's rendering steps, never inside a React
 * render or effect.
 *
 * Between `beforeprint` and `afterprint` the media turning off is ignored:
 * Chromium's print preview switches print media off and on again while it
 * builds the preview, and unmounting then would drop the lists from it.
 * `afterprint` reads the query instead of clearing the state, so emulated
 * print media keeps the copy mounted after a real print.
 */
export default function useIsPrinting(): boolean {
  const [printing, setPrinting] = useState(() => printMediaQuery()?.matches ?? false);

  useEffect(() => {
    const mediaQuery = printMediaQuery();
    let betweenPrintEvents = false;
    const onBeforePrint = () => {
      betweenPrintEvents = true;
      flushSync(() => setPrinting(true));
    };
    const onAfterPrint = () => {
      betweenPrintEvents = false;
      setPrinting(mediaQuery?.matches ?? false);
    };
    const onMediaChange = ({ matches }: { matches: boolean }) => {
      if (matches) flushSync(() => setPrinting(true));
      else if (!betweenPrintEvents) setPrinting(false);
    };

    window.addEventListener("beforeprint", onBeforePrint);
    window.addEventListener("afterprint", onAfterPrint);
    mediaQuery?.addEventListener("change", onMediaChange);
    return () => {
      window.removeEventListener("beforeprint", onBeforePrint);
      window.removeEventListener("afterprint", onAfterPrint);
      mediaQuery?.removeEventListener("change", onMediaChange);
    };
  }, []);

  return printing;
}
