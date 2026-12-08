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
 * tests, some PDF tooling), which changes the media without the events.
 */
export default function useIsPrinting(): boolean {
  const [printing, setPrinting] = useState(() => printMediaQuery()?.matches ?? false);

  useEffect(() => {
    const onBeforePrint = () => flushSync(() => setPrinting(true));
    const onAfterPrint = () => setPrinting(false);
    const onMediaChange = ({ matches }: { matches: boolean }) => setPrinting(matches);
    const mediaQuery = printMediaQuery();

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
