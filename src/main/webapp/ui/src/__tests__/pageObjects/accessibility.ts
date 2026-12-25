import axe from "axe-core";
import { expect } from "vitest";
import { cdp, server } from "vitest/browser";

type AriaAttrStandards = ReturnType<typeof axe.utils.getStandards>["ariaAttrs"];

/*
 * axe 4.14 resolves IDREF and IDREFS attributes through the reflected element
 * properties (`ariaLabelledByElements`, `ariaActiveDescendantElement` and the
 * like) before the attributes. Playwright's Firefox crashes the page when one of
 * those getters is read for an element that Playwright has just resolved by its
 * accessible name, for example a checkbox clicked by role right before a scan.
 * Upstream: https://bugzilla.mozilla.org/show_bug.cgi?id=2090055 (reading
 * element-reflection properties from two JavaScript contexts crashes Firefox).
 *
 * So, in Firefox and only for the duration of a scan, axe reads those
 * references from their attributes; every other ARIA property keeps its
 * reflection. Components set references only through attributes, so the checks
 * are unchanged. Remove this once that bug is fixed in the Firefox build
 * Playwright ships and the browser specs pass in Firefox without it.
 */
function elementReflectionStandards(): AriaAttrStandards {
  return Object.fromEntries(
    Object.entries(axe.utils.getStandards().ariaAttrs).filter(
      ([, standard]) => standard.type === "idref" || standard.type === "idrefs",
    ),
  );
}

async function withoutElementReflection<T>(scan: () => Promise<T>): Promise<T> {
  if (server.browser !== "firefox") return scan();
  const original = elementReflectionStandards();
  axe.configure({
    standards: {
      ariaAttrs: Object.fromEntries(
        Object.entries(original).map(([name, standard]) => [name, { ...standard, prop: undefined }]),
      ),
    },
  });
  try {
    return await scan();
  } finally {
    axe.configure({ standards: { ariaAttrs: original } });
  }
}

/*
 * Firefox reports aria-required-children on MUI DataGrid's role=grid element
 * because its virtual scroller has role=presentation but is focusable
 * (tabindex=-1), so the presentational role is ignored. That markup comes from
 * MUI, so this exception covers violations whose nodes are all DataGrid grids;
 * any other aria-required-children violation is reported.
 */
function isDataGridOnly(violation: axe.Result): boolean {
  return violation.nodes.every((node) => node.html.includes("MuiDataGrid-main"));
}

/** The violations a component test reports, after the exceptions listed below. */
export function reportedViolations(violations: readonly axe.Result[]): axe.Result[] {
  return violations.filter((v) => {
    /*
     * These violations are expected in component tests as we're not rendering
     * a complete page with proper document structure:
     *
     * 1. Component tests don't have main landmarks as they're isolated components
     * 2. Component tests typically don't have h1 headings as they're not full pages
     * 3. Content not in landmarks is expected in component testing context
     * 4. Dialogs that don't include a DialogTitle (e.g. PDF preview, which uses
     *    the document URL as its implicit title) trigger aria-dialog-name in
     *    component tests, where no page-level label is available to assign.
     * 5. TinyMCE renders its editable area inside an <iframe> without a title
     *    attribute; this is a known upstream limitation — the component-test
     *    wrapper has no page-level label to assign, and fixing it would require
     *    patching the TinyMCE init config in every consumer.
     * 6. Base UI gives its visually hidden focus guards role="button" only in
     *    WebKit so VoiceOver can focus them. They are internal sentinels rather
     *    than commands, so axe's accessible-name rule does not apply to them.
     */
    return (
      !(v.id === "aria-required-children" && isDataGridOnly(v)) &&
      !(v.id === "aria-command-name" && v.nodes.every(({ html }) => html.includes("data-base-ui-focus-guard"))) &&
      v.id !== "landmark-one-main" &&
      v.id !== "page-has-heading-one" &&
      v.id !== "region" &&
      v.id !== "aria-dialog-name" &&
      v.id !== "frame-title"
    );
  });
}

/**
 * Scans the whole document, or only `root` when a part of it (such as an open menu) is under test. Pass `rules` to run
 * only those axe rules, without the component-test exceptions in `reportedViolations`.
 */
export async function expectNoAxeViolations(
  root: Element | Document = document,
  { rules }: { rules?: string[] } = {},
): Promise<void> {
  if (rules) {
    const only = await withoutElementReflection(() => axe.run(root, { runOnly: { type: "rule", values: rules } }));
    expect(only.violations).toEqual([]);
    return;
  }
  const results = await withoutElementReflection(() => axe.run(root));
  expect(reportedViolations(results.violations)).toEqual([]);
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
