import { expect, type Locator, type Page, type Response } from "@playwright/test";

type LoadedEntry = { id: number; name: string; position: number };

/** Pointer click, or a key pressed on the card that already has keyboard focus. */
export type RibbonActivation = "click" | "Enter" | "Space";

/** A by-ID entry request takes about 50 ms; a key press that sends none fails fast instead of at the 30 s default. */
const KEY_ACTIVATION_TIMEOUT = 5_000;

const ENTRY_REQUEST = /\/journal\/ajax\/retrieveEntry(ById)?\//;

/** Legacy Mustache ribbon card; its id is "journalEntry<record id>" and its name span has a title. */
export function ribbonCard(page: Page, name: string): Locator {
  return page.locator(".journalEntry").filter({ has: page.getByTitle(`Name: '${name}'`) });
}

type OpenRibbonCardOptions = {
  /** URL prefix of the journal endpoints: "" for signed-in users, "/public/publicView" for guests. */
  pathPrefix?: string;
  /** Space only: runs while the key is held down, before it is released. */
  whileSpaceHeld?: () => Promise<void>;
};

/**
 * Opens a ribbon card and returns the loaded entry. The card must open its own
 * record by ID. Keys are pressed on the focused element without moving focus,
 * so a card that lost focus fails here instead of being re-focused.
 */
export async function openRibbonCard(
  page: Page,
  name: string,
  how: RibbonActivation = "click",
  { pathPrefix = "", whileSpaceHeld }: OpenRibbonCardOptions = {},
): Promise<LoadedEntry> {
  const card = ribbonCard(page, name);
  const cardId = Number((await card.getAttribute("id"))?.replace("journalEntry", ""));
  expect(Number.isInteger(cardId), `Ribbon card for "${name}" has a record ID`).toBe(true);
  const isEntryRequest = (res: Response) => ENTRY_REQUEST.test(new URL(res.url()).pathname);

  let response: Response;
  if (how === "click") {
    [response] = await Promise.all([page.waitForResponse(isEntryRequest), card.click()]);
  } else {
    await expect(card, `Ribbon card "${name}" has keyboard focus before ${how} is pressed`).toBeFocused({
      timeout: KEY_ACTIVATION_TIMEOUT,
    });
    const pressKey = async () => {
      if (how !== "Space") {
        await page.keyboard.press(how);
        return;
      }
      await page.keyboard.down("Space");
      try {
        await whileSpaceHeld?.();
      } finally {
        await page.keyboard.up("Space");
      }
    };
    // Together, so a failing whileSpaceHeld check does not leave the response wait to reject unhandled.
    [response] = await Promise.all([
      page.waitForResponse(isEntryRequest, { timeout: KEY_ACTIVATION_TIMEOUT }).catch(() => {
        throw new Error(
          `${how} on the focused ribbon card "${name}" sent no entry request within ${KEY_ACTIVATION_TIMEOUT} ms`,
        );
      }),
      pressKey(),
    ]);
  }
  expect(new URL(response.url()).pathname, `Opening a ribbon card (${how}) loads that record by ID`).toMatch(
    new RegExp(`^${pathPrefix}/journal/ajax/retrieveEntryById/\\d+/${cardId}$`),
  );
  expect(response.ok(), "Loading the opened notebook entry succeeds").toBe(true);
  const entry = (await response.json()) as LoadedEntry;
  expect(entry.id, "The opened entry is the activated card").toBe(cardId);
  return entry;
}

/** Kept for #1716's pointer callers. */
export async function clickRibbonCard(page: Page, name: string, pathPrefix = ""): Promise<LoadedEntry> {
  return openRibbonCard(page, name, "click", { pathPrefix });
}

/**
 * After a keyboard open the ribbon is drawn again; the opened card must be the
 * only current card and must have focus back.
 */
export async function expectFocusedCurrentRibbonCard(page: Page, name: string): Promise<void> {
  await expect(ribbonCard(page, name), `"${name}" is the current ribbon card`).toHaveAttribute("aria-current", "true");
  await expect(page.locator('.journalEntry[aria-current="true"]'), "Exactly one ribbon card is current").toHaveCount(1);
  await expect(ribbonCard(page, name), `Focus returns to "${name}" after the ribbon is redrawn`).toBeFocused();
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
    this.searchSubmit = page.getByRole("button", { name: "Search", exact: true });
  }

  entryThumbnail(name: string): Locator {
    return this.page.getByTitle(`Name: '${name}'`);
  }

  card(name: string): Locator {
    return ribbonCard(this.page, name);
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

  /**
   * Opens the named card with a key. The card must already have focus: the
   * caller focuses the first card, and later keys rely on restored focus and Tab.
   */
  async activateEntry(name: string, key: "Enter" | "Space", whileSpaceHeld?: () => Promise<void>): Promise<void> {
    const { total } = await this.getEntryCount();
    const entry = await openRibbonCard(this.page, name, key, { whileSpaceHeld });
    expect(entry.name).toBe(name);
    await this.waitForLoadedEntry(entry, total);
    await expectFocusedCurrentRibbonCard(this.page, name);
  }

  async next(how: "click" | "Enter" = "click"): Promise<void> {
    const { current } = await this.getEntryCount();
    await this.navigateAndWaitForEntry(this.nextButton, { position: current }, how);
  }

  async previous(how: "click" | "Enter" = "click"): Promise<void> {
    const { current } = await this.getEntryCount();
    await this.navigateAndWaitForEntry(this.prevButton, { position: current - 2 }, how);
  }

  private async navigateAndWaitForEntry(
    target: Locator,
    expected: { position: number },
    how: "click" | "Enter",
  ): Promise<void> {
    const { total } = await this.getEntryCount();
    if (how === "Enter") await target.focus();
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => new URL(res.url()).pathname.startsWith("/journal/ajax/retrieveEntry/")),
      how === "Enter" ? this.page.keyboard.press("Enter") : target.click(),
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
