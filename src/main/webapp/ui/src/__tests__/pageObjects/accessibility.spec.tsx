import axe from "axe-core";
import { afterEach, describe, expect, test } from "vitest";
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

  test("excuses MUI DataGrid's focusable presentational scroller", async () => {
    mount(`
      <div class="MuiDataGrid-main" role="grid" aria-label="Reagents" tabindex="-1">
        <div role="presentation" tabindex="-1">
          <div role="row"><div role="gridcell">Water</div></div>
        </div>
      </div>
    `);

    const unfiltered = await axe.run(document, { runOnly: ["aria-required-children"] });
    expect(unfiltered.violations).not.toEqual([]);
    await expectNoAxeViolations();
  });
});
