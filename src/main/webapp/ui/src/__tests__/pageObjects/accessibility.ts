import axe from "axe-core";
import { expect } from "vitest";
import { cdp, server } from "vitest/browser";

/*
 * In Firefox, MUI X gives the DataGrid's role=presentation virtual scroller
 * tabindex=-1, so axe ignores the presentational role and reports
 * aria-required-children on the grid. MUI X keeps that tabindex on purpose
 * (mui/mui-x#13891), so this exception is long-lived. It covers only Firefox
 * violations where every node is a DataGrid grid whose unallowed children are
 * all its virtual scroller; any other aria-required-children violation fails.
 */
function isFirefoxDataGridScroller(violation: axe.Result): boolean {
  return (
    server.browser === "firefox" &&
    violation.nodes.every((node) => {
      const unallowedChildren = node.any.flatMap((check) => check.relatedNodes ?? []);
      return (
        node.html.includes("MuiDataGrid-main") &&
        unallowedChildren.length > 0 &&
        unallowedChildren.every((child) => child.html.includes("MuiDataGrid-virtualScroller"))
      );
    })
  );
}

export async function expectNoAxeViolations(): Promise<void> {
  const results = await axe.run(document);
  expect(
    results.violations.filter((v) => {
      /*
       * Component tests mount a component into an otherwise empty page, so the
       * page-level best-practice rules cannot pass: there is no main landmark
       * (landmark-one-main), no h1 (page-has-heading-one), and the content is
       * not inside landmarks (region). They are filtered here rather than
       * disabled, so the raw axe results still report them.
       */
      return (
        !(v.id === "aria-required-children" && isFirefoxDataGridScroller(v)) &&
        v.id !== "landmark-one-main" &&
        v.id !== "page-has-heading-one" &&
        v.id !== "region"
      );
    }),
  ).toEqual([]);
}

/*
 * Emulates the `prefers-reduced-motion: reduce` media feature. Like the
 * contrast helpers below, this is driven via the Chrome DevTools Protocol and
 * is therefore chromium-only; on firefox/webkit it is a no-op, so gate any
 * assertion that depends on the emulated value behind `server.browser`.
 */
export async function emulateReducedMotion(): Promise<void> {
  if (server.browser !== "chromium") return;
  const session = cdp();
  await session.send("Emulation.setEmulatedMedia", {
    features: [{ name: "prefers-reduced-motion", value: "reduce" }],
  });
}

/*
 * Emulates the `prefers-contrast: more` media feature.
 *
 * Playwright's `page.emulateMedia` has no Vitest browser-mode equivalent, so we
 * drive it through the Chrome DevTools Protocol. CDP is only available with the
 * Playwright provider on Chromium; on Firefox/WebKit this is a no-op and the
 * accessibility scan still runs (just without the emulated media), preserving a
 * passing run across the configured browsers.
 */
export async function emulateHighContrast(): Promise<void> {
  if (server.browser !== "chromium") return;
  const session = cdp();
  await session.send("Emulation.setEmulatedMedia", {
    features: [{ name: "prefers-contrast", value: "more" }],
  });
}

/*
 * Emulates Windows High Contrast / forced-colors mode (`forced-colors: active`)
 * plus `prefers-contrast: more`. Like emulateHighContrast, this is driven via
 * the Chrome DevTools Protocol and is therefore chromium-only; on firefox/webkit
 * it is a no-op so the accessibility scan still runs.
 */
export async function emulateForcedColors(): Promise<void> {
  if (server.browser !== "chromium") return;
  const session = cdp();
  await session.send("Emulation.setEmulatedMedia", {
    features: [
      { name: "forced-colors", value: "active" },
      { name: "prefers-contrast", value: "more" },
    ],
  });
}
