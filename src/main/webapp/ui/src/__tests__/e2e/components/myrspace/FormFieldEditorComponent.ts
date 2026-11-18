import type { Locator, Page } from "@playwright/test";

export type FormFieldType = "Number" | "String" | "Text" | "Radio" | "Choice" | "Date" | "Time";

const TYPE_MENU_LABELS: Record<FormFieldType, string> = {
  Number: "Number",
  String: "String (one line of text)",
  Text: "Text (formatted text)",
  Radio: "Radio (one option)",
  Choice: "Choice (several options)",
  Date: "Date",
  Time: "Time",
};

/** One field of the form field editor: the shared field card with the ELN settings. */
export class FormFieldCardComponent {
  constructor(
    private readonly page: Page,
    readonly root: Locator,
  ) {}

  get nameInput(): Locator {
    return this.root.getByRole("textbox", { name: "Name", exact: true });
  }

  async setName(name: string): Promise<void> {
    await this.nameInput.fill(name);
  }

  async setMandatory(mandatory: boolean): Promise<void> {
    await this.root.getByRole("switch", { name: "Mandatory" }).setChecked(mandatory);
  }

  async addOption(option: string): Promise<void> {
    await this.root.getByRole("button", { name: "Add option" }).click();
    await this.root
      .getByRole("textbox", { name: /^Option \d+$/ })
      .last()
      .fill(option);
  }

  async fillNumberValues(values: { defaultValue?: string; min?: string; max?: string }): Promise<void> {
    if (values.min !== undefined) await this.root.getByRole("textbox", { name: "Minimum" }).fill(values.min);
    if (values.max !== undefined) await this.root.getByRole("textbox", { name: "Maximum" }).fill(values.max);
    if (values.defaultValue !== undefined) {
      await this.root.getByRole("textbox", { name: "Default value" }).fill(values.defaultValue);
    }
  }

  async fillTextDefault(value: string): Promise<void> {
    await this.root.getByRole("button", { name: /^Edit default text of/ }).click();
    const dialog = this.page.getByRole("dialog", { name: /^Default text of/ });
    await dialog.frameLocator("iframe").locator("body").fill(value);
    await dialog.getByRole("button", { name: "Done" }).click();
    await dialog.waitFor({ state: "hidden" });
  }

  /**
   * A Choice field's default selector for `option`: a radio while a single-selection field has at most one
   * default, otherwise a checkbox.
   */
  choiceDefault(kind: "radio" | "checkbox", option: string): Locator {
    return this.choiceDefaults(kind).and(this.root.getByRole(kind, { name: option, exact: true }));
  }

  /** All of a Choice field's default selectors of one kind. */
  choiceDefaults(kind: "radio" | "checkbox"): Locator {
    return this.root.getByRole("group", { name: /^(Default option|Selected by default)$/ }).getByRole(kind);
  }

  /** The button that clears a single-selection Choice field's default; shown only with radios. */
  get clearChoiceDefault(): Locator {
    return this.root.getByRole("button", { name: "Clear default" });
  }

  async setMultipleChoice(multiple: boolean): Promise<void> {
    await this.root.getByRole("switch", { name: "Multiple selection" }).setChecked(multiple);
  }

  async removeOption(option: string): Promise<void> {
    await this.root.getByRole("button", { name: `Remove option ${option}`, exact: true }).click();
  }

  /** The message a client check shows on this field. */
  problem(text: string): Locator {
    return this.root.getByText(text, { exact: true });
  }

  /** The "Shown when..." summary of the field's display rule. */
  get ruleSummary(): Locator {
    return this.root.getByText(/^Shown when /);
  }

  async moveToTop(): Promise<void> {
    await this.root.getByRole("button", { name: /to the top$/ }).click();
  }

  async delete(): Promise<void> {
    await this.root.getByRole("button", { name: /^Delete field / }).click();
  }
}

/** The React form field editor on the form editor page. */
export class FormFieldEditorComponent {
  readonly root: Locator;

  constructor(private readonly page: Page) {
    this.root = page.locator("#formFieldEditor");
  }

  async waitUntilLoaded(): Promise<void> {
    await this.root.getByRole("heading", { name: "Fields", level: 2 }).waitFor({ state: "visible" });
  }

  field(name: string): FormFieldCardComponent {
    return new FormFieldCardComponent(this.page, this.root.getByRole("region", { name, exact: true }));
  }

  /** The field at `index` in the form's order; the display rules panel is a region too, so it is left out. */
  fieldAt(index: number): FormFieldCardComponent {
    const fieldCards = this.root
      .getByRole("region")
      .filter({ hasNot: this.page.getByRole("heading", { name: "Display rules" }) });
    return new FormFieldCardComponent(this.page, fieldCards.nth(index));
  }

  /** Adds a field; the new field's name input has focus. */
  async addField(type: FormFieldType, name: string): Promise<FormFieldCardComponent> {
    await this.root.getByRole("button", { name: "Add field" }).click();
    await this.page.getByRole("menuitem", { name: TYPE_MENU_LABELS[type], exact: true }).click();
    await this.root.getByRole("textbox", { name: "Name", exact: true }).last().fill(name);
    return this.field(name);
  }

  /** Adds the rule "when `source` is any of `options`, show `targets`". */
  async addRule(source: string, options: ReadonlyArray<string>, targets: ReadonlyArray<string>): Promise<void> {
    await this.root.getByRole("button", { name: "Add rule" }).click();
    const rule = this.root.getByRole("listitem", { name: /^New rule/ });
    await rule.getByRole("combobox", { name: "Field", exact: true }).click();
    await this.page.getByRole("option", { name: source, exact: true }).click();
    for (const option of options) {
      await rule.getByRole("combobox", { name: "Options", exact: true }).click();
      await this.page.getByRole("option", { name: option, exact: true }).click();
      await this.page.keyboard.press("Escape");
    }
    for (const target of targets) {
      await rule.getByRole("combobox", { name: "Show these fields", exact: true }).click();
      await this.page.getByRole("option", { name: target, exact: true }).click();
      await this.page.keyboard.press("Escape");
    }
  }

  /** The alert shown when the toolbar could not save the fields. */
  get saveProblems(): Locator {
    return this.root.getByRole("alert");
  }
}
