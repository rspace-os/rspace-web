import { expect, type Locator, type Page } from "@playwright/test";
import { awaitTableRefresh, waitForWorkspaceAnimations } from "./WorkspaceTable";

export type SearchField =
  | "All"
  | "Text"
  | "Tag(s)"
  | "Name"
  | "Form"
  | "Template"
  | "Creation date"
  | "Last modified"
  | "Owner(s)"
  | "Attachment"
  | "Chemical";

export type AdvancedSearchField =
  | "Text"
  | "Tag(s)"
  | "Name"
  | "Form"
  | "Template"
  | "Creation date"
  | "Last modified"
  | "Owner(s)"
  | "Attachment"
  | "Within records";

export class WorkspaceSearchBar {
  readonly searchInput: Locator;
  readonly submitButton: Locator;
  readonly filterButton: Locator;
  readonly advancedToggle: Locator;
  readonly clearSearchButton: Locator;
  readonly saveDefaultButton: Locator;
  readonly isDefaultMessage: Locator;
  readonly defaultSearchButton: Locator;
  readonly clearDefaultSearchButton: Locator;
  readonly defaultSearchMenuButton: Locator;

  constructor(private readonly page: Page) {
    this.searchInput = page.getByRole("textbox", { name: "Search" });
    this.submitButton = page.getByRole("button", { name: "Search", exact: true }).first();
    this.filterButton = page.getByRole("button", { name: "Filters", exact: true });
    this.advancedToggle = page.getByRole("button", { name: "Advanced search", exact: true });
    this.clearSearchButton = page.getByRole("button", { name: "Clear search" });
    this.saveDefaultButton = page.getByRole("button", { name: "Save as default search", exact: true });
    this.isDefaultMessage = page.getByText("This is your default search", { exact: true });
    this.defaultSearchButton = page.getByRole("button", { name: "Default search", exact: true });
    this.clearDefaultSearchButton = page.getByRole("button", { name: "Clear default search", exact: true });
    this.defaultSearchMenuButton = page.getByRole("button", { name: "Default search options", exact: true });
  }

  /** Opens a Workspace URL that holds a search, and waits for its results. */
  async openSearchUrl(url: string): Promise<void> {
    await Promise.all([
      this.page.waitForResponse((res) => new URL(res.url()).pathname.endsWith("/workspace/ajax/search")),
      this.page.goto(url),
    ]);
    await this.page.locator('#file_table [data-test-id="blockUIImg"]').waitFor({ state: "hidden" });
    await waitForWorkspaceAnimations(this.page);
  }

  async runDefaultSearch(): Promise<void> {
    await Promise.all([
      this.page.waitForResponse((res) => new URL(res.url()).pathname.endsWith("/workspace/ajax/search")),
      this.defaultSearchButton.click(),
    ]);
    await this.page.locator('#file_table [data-test-id="blockUIImg"]').waitFor({ state: "hidden" });
    await waitForWorkspaceAnimations(this.page);
  }

  async removeDefaultSearch(): Promise<void> {
    await this.clearDefaultSearchButton.click();
    await this.defaultSearchButton.waitFor({ state: "hidden" });
  }

  /** Clears the default from the menu beside the Default search button, which works with any listing shown. */
  async clearDefaultSearchFromMenu(): Promise<void> {
    await this.defaultSearchMenuButton.click();
    await this.page.getByRole("menuitem", { name: "Clear default search", exact: true }).click();
    await this.defaultSearchButton.waitFor({ state: "hidden" });
  }

  async isSearchActive(): Promise<boolean> {
    return (await this.clearSearchButton.count()) > 0;
  }

  async setFilter(field: SearchField): Promise<void> {
    await this.filterButton.click();
    await this.page.getByRole("menuitem", { name: field, exact: true }).click();
  }

  async search(term: string): Promise<void> {
    await this.searchInput.fill(term);
    await awaitTableRefresh(this.page, async () => {
      await Promise.all([
        this.page.waitForResponse((res) => new URL(res.url()).pathname.endsWith("/workspace/ajax/search")),
        this.submitButton.click(),
      ]);
    });
  }

  async searchExpectingValidationError(term: string, message: string): Promise<void> {
    await this.searchInput.fill(term);
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => new URL(res.url()).pathname.endsWith("/workspace/ajax/search")),
      this.submitButton.click(),
    ]);
    expect(response.ok()).toBe(false);
    await expect(this.page.getByText(message)).toBeVisible();
  }

  async searchByOwner(query: string): Promise<void> {
    await this.setFilter("Owner(s)");
    const combobox = this.page.getByRole("combobox", { name: "Select owner(s)" });
    await combobox.fill(query);
    await this.page.getByRole("option", { name: query }).click();
    await awaitTableRefresh(this.page, async () => {
      await Promise.all([
        this.page.waitForResponse((res) => new URL(res.url()).pathname.endsWith("/workspace/ajax/search")),
        this.submitButton.click(),
      ]);
    });
  }

  async clearSearch(): Promise<void> {
    if (await this.isSearchActive()) {
      await awaitTableRefresh(this.page, async () => {
        await Promise.all([
          this.page.waitForResponse((res) => new URL(res.url()).pathname.includes("/workspace/ajax/view/")),
          this.clearSearchButton.click(),
        ]);
      });
    }
  }

  async isAdvancedOpen(): Promise<boolean> {
    return (await this.page.getByRole("button", { name: "Reset", exact: true }).count()) > 0;
  }

  async openAdvanced(): Promise<void> {
    if (!(await this.isAdvancedOpen())) {
      await this.advancedToggle.click();
    }
  }

  async closeAdvanced(): Promise<void> {
    if (await this.isAdvancedOpen()) {
      await this.advancedToggle.click();
    }
  }

  private advancedRows(): Locator {
    return this.page.getByRole("row").filter({ has: this.page.getByRole("combobox") });
  }

  private advancedRow(idx: number): Locator {
    return this.advancedRows().nth(idx);
  }

  private rowTypeCombobox(idx: number): Locator {
    return this.advancedRow(idx).getByRole("combobox", { name: "Search type", exact: true });
  }

  async addRow(): Promise<number> {
    const before = await this.advancedRows().count();
    await this.page.getByRole("button", { name: "Add new condition", exact: true }).click();
    return before;
  }

  async setRowType(idx: number, type: AdvancedSearchField): Promise<void> {
    const option = this.page.getByRole("option", { name: type, exact: true });
    if ((await option.count()) === 0) {
      await this.rowTypeCombobox(idx).click();
    }
    await option.click();
  }

  async setRowValue(idx: number, value: string): Promise<void> {
    await this.advancedRow(idx).getByRole("textbox", { name: "Search term", exact: true }).fill(value);
  }

  private rowValueCombobox(idx: number): Locator {
    return this.advancedRow(idx).getByRole("combobox").last();
  }

  async setRowOwner(idx: number, query: string): Promise<void> {
    const combobox = this.rowValueCombobox(idx);
    await combobox.fill(query);
    await this.page.getByRole("option", { name: query }).click();
  }

  async setRowTag(idx: number, tag: string): Promise<void> {
    const combobox = this.rowValueCombobox(idx);
    await combobox.fill(tag);
    await this.page.getByRole("option", { name: tag, exact: true }).click();
  }

  async setRowDateRange(idx: number, from?: string, to?: string): Promise<void> {
    if (from !== undefined) await this.advancedRow(idx).getByLabel("From", { exact: true }).fill(from);
    if (to !== undefined) await this.advancedRow(idx).getByLabel("To", { exact: true }).fill(to);
  }

  async removeRow(idx: number): Promise<void> {
    await this.advancedRow(idx).getByRole("button", { name: "Remove condition", exact: true }).click();
  }

  async setMatchMode(mode: "all" | "any"): Promise<void> {
    await this.page
      .getByRole("radio", { name: mode === "all" ? "Satisfy all conditions" : "Satisfy at least one condition" })
      .check();
  }

  async submitAdvanced(): Promise<void> {
    await awaitTableRefresh(this.page, async () => {
      await Promise.all([
        this.page.waitForResponse((res) => new URL(res.url()).pathname.endsWith("/workspace/ajax/search")),
        this.page.getByRole("button", { name: "Search", exact: true }).last().click(),
      ]);
    });
  }

  async resetAdvanced(): Promise<void> {
    await this.page.getByRole("button", { name: "Reset", exact: true }).click();
  }
}
