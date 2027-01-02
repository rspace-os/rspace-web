import { type Locator, page } from "vitest/browser";

export class HelpDocsPage {
  get help(): Locator {
    return page.getByRole("button", { name: "Open Help" });
  }

  get documentation(): Locator {
    return page.getByRole("menuitem", { name: "RSpace RSpace Documentation" });
  }

  async openHelp(): Promise<void> {
    await this.help.click();
  }

  async openDocumentation(): Promise<void> {
    await this.documentation.click();
  }
}
