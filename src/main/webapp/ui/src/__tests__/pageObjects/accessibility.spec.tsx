import axe from "axe-core";
import { afterEach, describe, expect, test } from "vitest";
import { server } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";

/*
 * The fixtures are deliberately invalid markup, so they are written as HTML
 * rather than JSX, which the linter would reject.
 */
function mount(html: string): void {
  const container = document.createElement("div");
  container.innerHTML = html;
  document.body.append(container);
}

/*
 * Firefox-only DataGrid markup: MUI X adds tabindex=-1 to the virtual scroller
 * in Firefox alone, but the fixture carries it in every engine.
 */
function mountDataGridWithFocusableScroller(): void {
  mount(`
    <div class="MuiDataGrid-main" role="grid" aria-label="Reagents" tabindex="-1">
      <div class="MuiDataGrid-virtualScroller" role="presentation" tabindex="-1">
        <div role="row"><div role="gridcell">Water</div></div>
      </div>
    </div>
  `);
}

afterEach(() => {
  document.body.replaceChildren();
});

describe("expectNoAxeViolations", () => {
  test("reports a menu that contains a focusable element that is not a menu item", async () => {
    mount(`
      <div role="menu" aria-label="Account">
        <div tabindex="0"></div>
        <div role="menuitem" tabindex="-1">Sign out</div>
      </div>
    `);

    await expect(expectNoAxeViolations()).rejects.toThrow();
  });

  test.runIf(server.browser === "firefox")(
    "excuses MUI DataGrid's focusable presentational scroller in Firefox",
    async () => {
      mountDataGridWithFocusableScroller();

      const unfiltered = await axe.run(document, { runOnly: ["aria-required-children"] });
      expect(unfiltered.violations).not.toEqual([]);
      await expectNoAxeViolations();
    },
  );

  test.skipIf(server.browser === "firefox")(
    "reports MUI DataGrid's focusable presentational scroller outside Firefox",
    async () => {
      mountDataGridWithFocusableScroller();

      await expect(expectNoAxeViolations()).rejects.toThrow();
    },
  );
});
