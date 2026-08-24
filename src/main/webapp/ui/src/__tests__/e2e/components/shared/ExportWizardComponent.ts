import { expect, type Locator, type Page } from "@playwright/test";
import { FilestoreExportStepComponent } from "./FilestoreExportStepComponent";

export type ExportFormat = "pdf" | "doc" | "xml" | "html" | "eln";

const FORMAT_ACCESSIBLE_NAME: Record<ExportFormat, string> = {
  pdf: "PDF file",
  doc: ".DOCX file",
  xml: ".ZIP bundle containing .XML files",
  html: ".ZIP bundle containing .HTML files",
  eln: "RO-Crate",
};

export type LinkedDocumentsDepth = "none" | 1 | 2 | 3 | "infinity";

const LINKED_DOCUMENTS_OPTION_TEXT: Record<LinkedDocumentsDepth, string> = {
  none: "Don't include linked documents",
  1: "Include linked documents to depth 1",
  2: "Include linked documents to depth 2",
  3: "Include linked documents to depth 3",
  infinity: "Include linked documents to depth infinity",
};

export class ExportWizardComponent {
  readonly root: Locator;
  readonly backButton: Locator;
  readonly cancelButton: Locator;

  private readonly filestoreStep: FilestoreExportStepComponent;

  constructor(page: Page) {
    this.root = page.getByRole("dialog");
    this.filestoreStep = new FilestoreExportStepComponent(page);
    this.backButton = this.root.getByRole("button", { name: "Back", exact: true });
    this.cancelButton = this.root.getByRole("button", { name: "Cancel" });
  }

  async waitForOpen(): Promise<void> {
    await this.root.waitFor({ state: "visible" });
  }

  async selectFormat(format: ExportFormat): Promise<void> {
    await this.root.getByRole("radio", { name: FORMAT_ACCESSIBLE_NAME[format] }).click();
  }

  async setExportToRepository(enabled: boolean): Promise<void> {
    const toggle = this.root.getByRole("checkbox", { name: "Export to a repository", exact: true });
    if ((await toggle.isChecked()) !== enabled) {
      await toggle.click();
    }
  }

  async setIncludeFilestoreLinks(enabled: boolean): Promise<void> {
    await this.root.getByRole("checkbox", { name: "Include filestore links", exact: true }).setChecked(enabled);
  }

  async setReportToRaid(enabled: boolean): Promise<void> {
    const toggle = this.root.getByRole("checkbox", { name: "Report to RAiD", exact: true });
    if ((await toggle.isChecked()) !== enabled) {
      await toggle.click();
    }
  }

  async selectRepository(repoDisplayName: string, alias?: string): Promise<void> {
    const accessibleName = alias === undefined ? repoDisplayName : `${repoDisplayName} - ${alias}`;
    await this.root.getByRole("radio", { name: accessibleName, exact: true }).click();
  }

  async fillTitle(title: string): Promise<void> {
    await this.root.getByRole("textbox", { name: "Title", exact: true }).fill(title);
  }

  async fillDescription(description: string): Promise<void> {
    await this.root.getByRole("textbox", { name: "Description", exact: true }).fill(description);
  }

  async selectRepositorySubject(subject: string): Promise<void> {
    await this.root.getByRole("combobox", { name: "Subject", exact: false }).click();
    await this.root.page().getByRole("option", { name: subject, exact: true }).click();
  }

  async selectRepositoryLicense(license: string): Promise<void> {
    await this.root.getByRole("combobox", { name: "License", exact: false }).click();
    await this.root.page().getByRole("option", { name: license, exact: true }).click();
  }

  async fillAbstract(text: string): Promise<void> {
    await this.root.getByRole("textbox", { name: "Add an abstract", exact: true }).fill(text);
  }

  async selectResearchDomain(domain: string): Promise<void> {
    await this.root.getByRole("combobox", { name: "Research Domain", exact: false }).click();
    await this.root.page().getByRole("option", { name: domain, exact: true }).click();
  }

  async selectGrantingOrganization(query: string, optionName: string): Promise<void> {
    const input = this.root.getByRole("combobox", { name: "Granting Organization", exact: false });
    await input.fill(query);
    await this.root.page().getByRole("option", { name: optionName, exact: true }).click();
  }

  async fillFileName(name: string): Promise<void> {
    await this.root.getByRole("textbox", { name: "File name", exact: true }).fill(name);
  }

  async selectLinkedDocumentsDepth(depth: LinkedDocumentsDepth): Promise<void> {
    await this.root.locator('[data-test-id="include-links"]').getByRole("combobox").click();
    await this.root.page().getByRole("option", { name: LINKED_DOCUMENTS_OPTION_TEXT[depth] }).click();
  }

  async fillExportDescription(description: string): Promise<void> {
    await this.root.getByRole("textbox", { name: "Export Description (optional)" }).fill(description);
  }

  async next(): Promise<void> {
    const formatStep = this.root.getByRole("radiogroup", { name: "Select Export" });
    await this.root.getByRole("button", { name: "Next", exact: true }).click();
    await formatStep.waitFor({ state: "hidden" });
  }

  /** Returns once the previous step has replaced the current one. */
  async back(): Promise<void> {
    const currentStep = await this.root.innerText();
    await this.backButton.click();
    await expect.poll(() => this.root.innerText()).not.toBe(currentStep);
  }

  async nextToFilestoreLinks(): Promise<FilestoreExportStepComponent> {
    await this.next();
    await this.filestoreStep.waitForOpen();
    return this.filestoreStep;
  }

  async submit(): Promise<void> {
    await this.root.getByRole("button", { name: "Export", exact: true }).click();
    await this.root.waitFor({ state: "hidden" });
  }
}
