import { type Locator, page, userEvent } from "vitest/browser";

export class GalaxyPage {
  server(alias: string): Locator {
    return page.getByRole("radio", { name: alias, exact: true });
  }

  get selectAllRows(): Locator {
    return page.getByRole("checkbox", { name: "Select all rows" });
  }

  get historyLink(): Locator {
    return page.getByRole("link", { name: "Uploaded history" });
  }

  async selectAll(): Promise<void> {
    await userEvent.click(this.selectAllRows);
  }
}
