// Developed with funding from the Digital Research Alliance of Canada
import type { Locator, Page } from "@playwright/test";
import type { FilestoreCredentials } from "@/__tests__/e2e/components/gallery/FilestoreLoginDialog";

/** The jQuery UI login of the older pages (netFiles_login.jsp), opened when the session has no client. */
export class LegacyFilestoreLoginDialog {
  readonly root: Locator;

  constructor(page: Page) {
    this.root = page.getByRole("dialog", { name: "Login Required" });
  }

  async login({ username, password }: FilestoreCredentials): Promise<void> {
    await this.root.waitFor({ state: "visible" });
    // the inputs have no label, so the JSP ids are the only stable handle
    await this.root.locator("#nfsUsername").fill(username);
    await this.root.locator("#nfsPassword").fill(password);
    await this.root.getByRole("button", { name: "OK" }).click();
    await this.root.waitFor({ state: "hidden" });
  }
}
