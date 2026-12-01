import type { Locator, Page } from "@playwright/test";

export class InviteMembersDialogComponent {
  readonly root: Locator;
  /** The "Available users" column; it comes first and its list has no accessible name. */
  readonly availableUsers: Locator;
  private readonly availableSearch: Locator;

  constructor(page: Page) {
    this.root = page.getByRole("dialog");
    this.availableUsers = this.root.getByRole("list").first().getByRole("listitem");
    this.availableSearch = this.root.getByRole("searchbox").first();
  }

  async waitUntilVisible(): Promise<void> {
    await this.root.getByRole("heading", { name: "Invite members" }).waitFor({ state: "visible" });
  }

  availableUser(username: string): Locator {
    return this.availableUsers.filter({ hasText: username });
  }

  async filterAvailable(text: string): Promise<void> {
    await this.availableSearch.fill(text);
  }

  async invite(username: string): Promise<void> {
    await this.filterAvailable(username);
    await this.root.locator(`[data-test-id="select-option-${username}"]`).click();
    await this.root.locator('[data-test-id="button-add-selected"]').click();
    await this.root.getByRole("button", { name: "Invite", exact: true }).click();
    await this.root.waitFor({ state: "hidden" });
  }
}
