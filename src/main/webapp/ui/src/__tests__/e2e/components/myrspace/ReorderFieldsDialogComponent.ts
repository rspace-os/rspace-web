import type { Locator, Page } from "@playwright/test";
import type { FormFieldType } from "./FieldEditorDialogComponent";

export type ReorderAction = "Top" | "Up" | "Down" | "Bottom";

export class ReorderFieldsDialogComponent {
  readonly root: Locator;

  constructor(private readonly page: Page) {
    this.root = page.getByRole("dialog", { name: "Order Form Fields" });
  }

  async waitUntilVisible(): Promise<void> {
    await this.root.waitFor({ state: "visible" });
  }

  async select(fieldName: string, type: FormFieldType): Promise<void> {
    await this.root
      .getByRole("row")
      .filter({ hasText: `${fieldName.toLowerCase()} (${type.toLowerCase()})` })
      .getByRole("radio")
      .check();
  }

  async move(action: ReorderAction): Promise<void> {
    await this.root.getByRole("button", { name: action, exact: true }).click();
  }

  /** Done saves the order, then reloads the form page; the dialog only goes away with the old page. */
  async done(): Promise<void> {
    await Promise.all([this.page.waitForEvent("load"), this.root.getByRole("button", { name: "Done" }).click()]);
    await this.root.waitFor({ state: "hidden" });
  }
}
