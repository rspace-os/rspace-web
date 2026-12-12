import { expect, type Locator } from "@playwright/test";
import {
  clickRibbonCard,
  expectFocusedCurrentRibbonCard,
  openRibbonCard,
  ribbonCard,
} from "@/__tests__/e2e/components/notebook/NotebookEntryStrip";
import { BasePage } from "../BasePage";

/** Guests reach the journal endpoints under this prefix. */
const GUEST_JOURNAL_PREFIX = "/public/publicView";

export class PublicDocumentPage extends BasePage {
  readonly path = "/public/publishedView/document";

  async openAt(href: string): Promise<void> {
    await this.page.goto(href);
  }

  title(name: string): Locator {
    return this.page.getByRole("heading", { name, level: 1 });
  }

  summary(summary: string): Locator {
    return this.page.getByRole("heading", { name: summary, level: 3 });
  }

  contact(email: string): Locator {
    return this.page.getByRole("heading", { name: `contact: ${email}`, level: 3 });
  }

  entryCounter(current: number, total: number): Locator {
    return this.page.getByText(`Entry ${current} of ${total}`, { exact: true });
  }

  entryThumbnail(name: string): Locator {
    return this.page.getByTitle(`Name: '${name}'`);
  }

  /** Opens the named entry from the notebook ribbon and waits for its counter. */
  async clickEntry(name: string, total: number): Promise<void> {
    const entry = await clickRibbonCard(this.page, name, GUEST_JOURNAL_PREFIX);
    await expect(this.entryCounter(entry.position + 1, total)).toBeVisible();
  }

  card(name: string): Locator {
    return ribbonCard(this.page, name);
  }

  /** Opens the focused card for the named entry with a key; focus must come back to it. */
  async activateEntry(name: string, total: number, key: "Enter" | "Space"): Promise<void> {
    const entry = await openRibbonCard(this.page, name, key, { pathPrefix: GUEST_JOURNAL_PREFIX });
    await expect(this.entryCounter(entry.position + 1, total)).toBeVisible();
    await expectFocusedCurrentRibbonCard(this.page, name);
  }

  async robotsMeta(): Promise<string | null> {
    return this.page.evaluate(() => document.querySelector('meta[name="robots"]')?.getAttribute("content") ?? null);
  }

  async descriptionMeta(): Promise<string | null> {
    return this.page.evaluate(
      () => document.querySelector('meta[name="description"]')?.getAttribute("content") ?? null,
    );
  }

  async reload(): Promise<void> {
    await this.page.reload();
  }
}
