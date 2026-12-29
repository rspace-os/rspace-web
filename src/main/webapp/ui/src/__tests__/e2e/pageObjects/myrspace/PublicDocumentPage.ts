import { expect, type Locator } from "@playwright/test";
import { clickRibbonCard } from "@/__tests__/e2e/components/notebook/NotebookEntryStrip";
import { BasePage } from "../BasePage";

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
    const entry = await clickRibbonCard(this.page, name);
    await expect(this.entryCounter(entry.position + 1, total)).toBeVisible();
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
