import { expect, type Locator, type Page } from "@playwright/test";

type LoadedEntry = { id: number; name: string; position: number };

/**
 * Clicks a ribbon card and returns the loaded entry. A card click must open
 * that card's record by ID, not by its position in the ribbon page.
 */
export async function clickRibbonCard(page: Page, name: string): Promise<LoadedEntry> {
  // Legacy Mustache ribbon: the card has no role; its id is "journalEntry<record id>".
  const card = page.locator(".journalEntry").filter({ has: page.getByTitle(`Name: '${name}'`) });
  const cardId = Number((await card.getAttribute("id"))?.replace("journalEntry", ""));
  expect(Number.isInteger(cardId), `Ribbon card for "${name}" has a record ID`).toBe(true);
  const [response] = await Promise.all([
    page.waitForResponse((res) => /\/journal\/ajax\/retrieveEntry(ById)?\//.test(new URL(res.url()).pathname)),
    card.click(),
  ]);
  expect(new URL(response.url()).pathname, "A ribbon click loads the clicked record by ID").toMatch(
    new RegExp(`/journal/ajax/retrieveEntryById/\\d+/${cardId}$`),
  );
  expect(response.ok(), "Loading the clicked notebook entry succeeds").toBe(true);
  const entry = (await response.json()) as LoadedEntry;
  expect(entry.id, "The opened entry is the clicked card").toBe(cardId);
  return entry;
}

export class NotebookEntryStrip {
  readonly entryCounter: Locator;
  readonly nextButton: Locator;
  readonly prevButton: Locator;
  readonly searchInput: Locator;
  readonly searchSubmit: Locator;

  constructor(private readonly page: Page) {
    this.entryCounter = page.locator("#notebookNameAndEntryNumber");
    this.nextButton = page.locator("#nextEntryButton");
    this.prevButton = page.locator("#prevEntryButton");
    this.searchInput = page.getByRole("textbox", { name: "Search Notebook..." });
    this.searchSubmit = page.getByRole("button", { name: "Search" });
  }

  entryThumbnail(name: string): Locator {
    return this.page.getByTitle(`Name: '${name}'`);
  }

  async clickEntry(name: string): Promise<void> {
    const currentName = this.page.locator("#recordNameInHeader");
    if ((await currentName.textContent()) === name) {
      await this.waitForEntryContent(name);
      return;
    }
    const { total } = await this.getEntryCount();
    const entry = await clickRibbonCard(this.page, name);
    expect(entry.name).toBe(name);
    await this.waitForLoadedEntry(entry, total);
  }

  async next(): Promise<void> {
    const { current } = await this.getEntryCount();
    await this.navigateAndWaitForEntry(this.nextButton, { position: current });
  }

  async previous(): Promise<void> {
    const { current } = await this.getEntryCount();
    await this.navigateAndWaitForEntry(this.prevButton, { position: current - 2 });
  }

  private async navigateAndWaitForEntry(target: Locator, expected: { position: number }): Promise<void> {
    const { total } = await this.getEntryCount();
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => new URL(res.url()).pathname.startsWith("/journal/ajax/retrieveEntry/")),
      target.click(),
    ]);
    expect(response.ok(), "Loading the requested notebook entry succeeds").toBe(true);
    const entry = (await response.json()) as LoadedEntry;
    expect(entry.position).toBe(expected.position);
    await this.waitForLoadedEntry(entry, total);
  }

  private async waitForLoadedEntry(entry: LoadedEntry, total: number): Promise<void> {
    // The counter is temporarily emptied before journal.js renders the new entry.
    // Wait for the complete position and identity rather than accepting that loading state.
    await expect(this.entryCounter).toHaveText(`Entry ${entry.position + 1} of ${total}`);
    await this.waitForEntryContent(entry.name);
    await expect(this.page.getByRole("link", { name: `SD${entry.id}`, exact: true })).toHaveAttribute(
      "href",
      `/globalId/SD${entry.id}`,
    );
  }

  private async waitForEntryContent(name: string): Promise<void> {
    await expect(this.page.locator("#recordNameInHeader")).toHaveText(name);
    await expect(this.page.locator("#journalPageLoading")).toBeHidden();
    await this.getEntryCount();
  }

  async getEntryCount(): Promise<{ current: number; total: number }> {
    let result: { current: number; total: number } | null = null;
    await expect
      .poll(
        async () => {
          const text = (await this.entryCounter.innerText()).trim();
          const parts = text.split(" ");
          const current = Number(parts[1]);
          const total = Number(parts[3]);
          const valid =
            Number.isInteger(current) &&
            Number.isInteger(total) &&
            current > 0 &&
            current <= total &&
            text === `Entry ${current} of ${total}`;
          result = valid ? { current, total } : null;
          return valid ? true : text;
        },
        { message: "Notebook displays a complete entry counter" },
      )
      .toBe(true);
    if (result === null) throw new Error("Notebook entry counter did not become ready.");
    return result;
  }

  async search(query: string): Promise<void> {
    await this.searchInput.fill(query);
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/journal/ajax/quicksearch/")),
      this.searchSubmit.click(),
    ]);
    expect(response.ok(), `Notebook entry search returned HTTP ${response.status()}`).toBe(true);
  }
}
