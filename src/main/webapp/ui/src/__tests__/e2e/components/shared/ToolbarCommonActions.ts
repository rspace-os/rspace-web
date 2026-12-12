import type { Locator, Page } from "@playwright/test";

export class ToolbarCommonActions {
  readonly closeLink: Locator;
  readonly deleteButton: Locator;
  readonly exportButton: Locator;
  readonly printButton: Locator;

  constructor(page: Page) {
    this.closeLink = page
      .getByRole("link", { name: "Close", exact: true })
      .or(page.getByRole("link", { name: "Back", exact: true }));
    // Exact names: notebook ribbon cards are buttons named after their entries.
    this.deleteButton = page.getByRole("button", { name: "Delete", exact: true });
    this.exportButton = page.getByRole("button", { name: "Export", exact: true });
    this.printButton = page.getByRole("button", { name: "Print", exact: true });
  }
}
