import type { FrameLocator, Locator, Page } from "@playwright/test";

export type FormFieldType = "Number" | "String" | "Text" | "Radio" | "Choice" | "Date" | "Time";

export class FieldEditorDialogComponent {
  readonly root: Locator;

  constructor(private readonly page: Page) {
    this.root = page.getByRole("dialog", { name: "Field Editor" });
  }

  async waitUntilVisible(): Promise<void> {
    await this.root.waitFor({ state: "visible" });
  }

  /** Every field form in the dialog; a single field is being edited when there is exactly one. */
  get fieldForms(): Locator {
    return this.root.getByRole("group", { name: "Edit field" });
  }

  private get fieldGroup(): Locator {
    return this.fieldForms;
  }

  /** Chooses a type without waiting for its form to load. */
  async chooseType(type: FormFieldType): Promise<void> {
    await this.root.getByRole("combobox", { name: "Field Type" }).selectOption(type);
  }

  async selectType(type: FormFieldType): Promise<void> {
    await this.chooseType(type);
    await this.fieldGroup.waitFor({ state: "visible" });
  }

  async setName(name: string): Promise<void> {
    await this.fieldGroup.getByRole("textbox", { name: "Name", exact: true }).fill(name);
  }

  async setRequired(required: boolean): Promise<void> {
    await this.fieldGroup.locator("#mandatoryCheckbox").setChecked(required);
  }

  async fillNumberValues(values: { defaultValue?: string; min?: string; max?: string }): Promise<void> {
    if (values.defaultValue !== undefined) {
      await this.fieldGroup.getByRole("textbox", { name: "Default Value" }).fill(values.defaultValue);
    }
    if (values.min !== undefined) {
      await this.fieldGroup.getByRole("textbox", { name: "Min Value" }).fill(values.min);
    }
    if (values.max !== undefined) {
      await this.fieldGroup.getByRole("textbox", { name: "Max Value" }).fill(values.max);
    }
  }

  /** TinyMCE titles its iframe with the Default Value label. */
  private get textDefaultEditor(): FrameLocator {
    return this.fieldGroup.getByTitle("Default Value", { exact: true }).contentFrame();
  }

  async fillTextDefault(value: string): Promise<void> {
    await this.textDefaultEditor.locator("body").fill(value);
  }

  async insertTextDefaultTable(cellText: string): Promise<void> {
    await this.insertTableButton.click();
    await this.page.getByRole("menuitem", { name: "Insert Table", exact: true }).hover();
    // The picker's cells share one "0x0" label until hovered; the first cell inserts a 1x1 table.
    await this.page.locator(".tox-insert-table-picker").getByRole("button").first().click();
    await this.textDefaultEditor.getByRole("cell").click();
    await this.page.keyboard.insertText(cellText);
  }

  get textDefaultBody(): Locator {
    return this.textDefaultEditor.locator("body");
  }

  get insertTableButton(): Locator {
    return this.fieldGroup.getByRole("button", { name: "Insert Table", exact: true });
  }

  textDefaultCell(text: string): Locator {
    return this.textDefaultEditor.getByRole("cell", { name: text, exact: true });
  }

  async appendToTextDefaultCell(cellText: string, suffix: string): Promise<void> {
    const cell = this.textDefaultCell(cellText);
    const box = await cell.boundingBox();
    if (!box) throw new Error(`Text default cell "${cellText}" is not visible`);
    // Click past the end of the text, clear of the column resize handle: End leaves Firefox's caret
    // before the last character of this text.
    await cell.click({ position: { x: box.width - 10, y: box.height / 2 } });
    await this.page.keyboard.insertText(suffix);
  }

  async hasTextDefaultEditorInstance(): Promise<boolean> {
    return this.page.evaluate(() => {
      const { tinymce } = window as unknown as { tinymce: { get: (id: string) => unknown } };
      return tinymce.get("field_defaultvaluestring") !== null;
    });
  }

  async addOption(option: string): Promise<void> {
    await this.fieldGroup.locator("#addChoiceName, #addRadioName").fill(option);
    await this.fieldGroup.getByRole("button", { name: "Add New" }).click();
  }

  async selectDefaultOption(type: "Radio" | "Choice", option: string): Promise<void> {
    const optionRow = this.fieldGroup.locator("li").filter({ hasText: option });
    const radio = optionRow.getByRole("radio");
    const input = type === "Radio" ? radio : optionRow.getByRole("checkbox").or(radio);
    await input.check();
  }

  /** Choice default selectors: radios for a single-selection field, checkboxes otherwise. */
  choiceDefaultOption(role: "checkbox" | "radio", option: string): Locator {
    return this.fieldGroup.getByRole(role, { name: option, exact: true });
  }

  async deleteChoiceOption(option: string): Promise<void> {
    const optionInput = this.root.page().getByLabel(option, { exact: true });
    await this.fieldGroup
      .locator("#choiceFields li")
      .filter({ has: optionInput })
      .getByRole("link", { name: "(Delete)" })
      .click();
  }

  clearChoiceDefaultButton(): Locator {
    return this.fieldGroup.getByRole("button", { name: "Clear default" });
  }

  async setMultipleChoice(multiple: boolean): Promise<void> {
    await this.fieldGroup.getByRole("radio", { name: multiple ? "yes" : "no", exact: true }).check();
  }

  async setSortAlphabetically(checked: boolean): Promise<void> {
    await this.fieldGroup.getByLabel("Sort alphabetically").setChecked(checked);
  }

  async setShowAsPicklist(checked: boolean): Promise<void> {
    await this.fieldGroup.getByLabel("Display as a picklist?").setChecked(checked);
  }

  async uploadOptionsFile(filePath: string): Promise<void> {
    await this.fieldGroup.getByLabel("Or upload from a file").setInputFiles(filePath);
    await this.fieldGroup.getByRole("button", { name: "Read file" }).click();
  }

  async save(): Promise<void> {
    await this.root.getByRole("button", { name: "Save", exact: true }).click();
    await this.root.waitFor({ state: "hidden" });
  }

  async saveExpectingValidationError(): Promise<void> {
    await this.root.getByRole("button", { name: "Save", exact: true }).click();
    await this.root.getByRole("img", { name: "Warning" }).waitFor({ state: "visible" });
  }

  async cancel(): Promise<void> {
    await this.root.getByRole("button", { name: "Cancel" }).click();
    await this.root.waitFor({ state: "hidden" });
  }
}
