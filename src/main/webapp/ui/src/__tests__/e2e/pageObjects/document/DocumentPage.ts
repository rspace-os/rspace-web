import { type Dialog, type Download, expect, type Locator, type Page } from "@playwright/test";
import { AttachmentsSection } from "@/__tests__/e2e/components/document/AttachmentsSection";
import { resolveFieldId } from "@/__tests__/e2e/components/document/DocumentFieldHelpers";
import { DocumentHeader } from "@/__tests__/e2e/components/document/DocumentHeader";
import { DocumentViewToolbar } from "@/__tests__/e2e/components/document/DocumentViewToolbar";
import { FilestoreLinkDetailsDialog } from "@/__tests__/e2e/components/document/FilestoreLinkDetailsDialog";
import { LegacyFilestoreLoginDialog } from "@/__tests__/e2e/components/document/LegacyFilestoreLoginDialog";
import { MaterialsDialogComponent } from "@/__tests__/e2e/components/document/MaterialsDialogComponent";
import { SignDocumentDialogComponent } from "@/__tests__/e2e/components/document/SignDocumentDialogComponent";
import { signedStatusLocator } from "@/__tests__/e2e/components/document/SignedStatus";
import { SigningDialogComponent } from "@/__tests__/e2e/components/document/SigningDialogComponent";
import { StoichiometryTableComponent } from "@/__tests__/e2e/components/document/StoichiometryTableComponent";
import { TinyMceEditor } from "@/__tests__/e2e/components/document/TinyMceEditor";
import { WitnessDocumentDialogComponent } from "@/__tests__/e2e/components/document/WitnessDocumentDialogComponent";
import type { FilestoreCredentials } from "@/__tests__/e2e/components/gallery/FilestoreLoginDialog";
import { ExportWizardComponent } from "@/__tests__/e2e/components/shared/ExportWizardComponent";
import type { RecordInfoDialog } from "@/__tests__/e2e/components/shared/RecordInfoDialog";
import { AppriseAlertComponent } from "@/__tests__/e2e/components/system/AppriseAlertComponent";
import { waitForWorkspaceAnimations } from "@/__tests__/e2e/components/workspace/WorkspaceTable";
import { innerTexts } from "@/__tests__/e2e/locatorTexts";
import { BasePage } from "../BasePage";

export class DocumentPage extends BasePage {
  readonly path = "/workspace/editor/structuredDocument";

  readonly header: DocumentHeader;
  readonly toolbar: DocumentViewToolbar;
  readonly attachments: AttachmentsSection;
  readonly signingDialog: SigningDialogComponent;
  readonly filestoreLinkDetails: FilestoreLinkDetailsDialog;
  private readonly legacyFilestoreLogin: LegacyFilestoreLoginDialog;
  readonly exportWizard: ExportWizardComponent;
  readonly editingStatus: Locator;
  readonly lastModifiedDates: Locator;
  /** Any signed/witnessed banner; count 0 once isLoaded() resolves means the record is unsigned. */
  readonly signedStatus: Locator;
  readonly witnessedStatus: Locator;

  constructor(page: Page) {
    super(page);
    this.header = new DocumentHeader(page);
    this.toolbar = new DocumentViewToolbar(page);
    this.attachments = new AttachmentsSection(page);
    this.signingDialog = new SigningDialogComponent(page);
    this.filestoreLinkDetails = new FilestoreLinkDetailsDialog(page);
    this.legacyFilestoreLogin = new LegacyFilestoreLoginDialog(page);
    this.exportWizard = new ExportWizardComponent(page);
    // Legacy JSP status banner; the same indicator covers document and entry editing.
    this.editingStatus = page.locator("#editingStatus");
    this.lastModifiedDates = page.getByText("Last modified:", { exact: false });
    this.signedStatus = signedStatusLocator(page);
    this.witnessedStatus = page.locator("#witnessedStatus");
  }

  async openExport(): Promise<ExportWizardComponent> {
    await this.toolbar.actions.exportButton.click();
    await this.exportWizard.waitForOpen();
    return this.exportWizard;
  }

  async openFilestoreLink(name: string): Promise<FilestoreLinkDetailsDialog> {
    await this.page.getByRole("link", { name, exact: true }).click();
    await this.filestoreLinkDetails.waitForOpen();
    return this.filestoreLinkDetails;
  }

  /**
   * Downloads a linked file through the link details. Requires the login dialog of the older pages: it appears only
   * when this web session holds no client for the file system.
   */
  async downloadFilestoreLink(name: string, { loginWith }: { loginWith: FilestoreCredentials }): Promise<Download> {
    const details = await this.openFilestoreLink(name);
    await details.root.getByRole("button", { name: "Download" }).click();
    const [download] = await Promise.all([
      this.page.waitForEvent("download"),
      this.legacyFilestoreLogin.login(loginWith),
    ]);
    return download;
  }

  getId(): number {
    return Number(this.page.url().split("/structuredDocument/")[1].split("?")[0]);
  }

  async isLoaded(): Promise<void> {
    await this.page.waitForURL("**/workspace/editor/structuredDocument/**");
    await this.page.locator("#status .state:not(#editingStatus):visible").waitFor({ state: "visible" });
    await this.toolbar.mounted.waitFor({ state: "visible" });
  }

  /** True when shared with this user at READ only (status.tag's #viewAmberStatusReadPermission). */
  async isReadOnly(): Promise<boolean> {
    return this.page.locator("#viewAmberStatusReadPermission").isVisible();
  }

  async getFieldViewContent(fieldName: string, index = 0): Promise<Locator> {
    const fieldId = await resolveFieldId(this.page, fieldName, index, "getFieldViewContent");
    const content = this.page.locator(`#div_rtf_${fieldId}`);
    await content.waitFor({ state: "visible" });
    return content;
  }

  async equationInField(fieldName: string, index = 0): Promise<Locator> {
    const content = await this.getFieldViewContent(fieldName, index);
    // TinyMCE equations expose their persisted LaTeX on this application-owned element.
    return content.locator(".rsEquation");
  }

  /** A saved reaction table renders read-only, directly in the field, once the document is reopened. */
  async getStoichiometryTable(fieldName: string, index = 0): Promise<StoichiometryTableComponent> {
    const content = await this.getFieldViewContent(fieldName, index);
    return new StoichiometryTableComponent(content);
  }

  async openListOfMaterials(name: string, fieldIndex = 0): Promise<MaterialsDialogComponent> {
    await this.page
      .getByRole("button", { name: "Show list of materials associated with this field", exact: true })
      .nth(fieldIndex)
      .click();
    await this.page.getByRole("menuitem", { name: `1: ${name}`, exact: true }).click();
    const dialog = new MaterialsDialogComponent(this.page);
    await dialog.waitForOpen();
    return dialog;
  }

  /** Reads an "Ontologies" field's tag list in view mode: one tag per rendered <p>. */
  async getOntologyTags(index = 0): Promise<string[]> {
    const field = await this.getFieldViewContent("Ontologies", index);
    const lines = await innerTexts(field.locator("p"));
    return lines.map((line) => line.trim()).filter((line) => line.length > 0);
  }

  /** Reads the external ontology metadata and term identities written by the CSV importer. */
  async getImportedOntology(index = 0): Promise<{
    name: string;
    version: string;
    terms: Array<{ label: string; uri: string }>;
  }> {
    const field = await this.getFieldViewContent("Ontologies", index);
    // OntologyDocManager stores this serialization as the field's displayed text.
    const [name, version, ...terms] = (await field.innerText()).trim().split("__RSP_EXTONT_TAG_DELIM__");
    const namePrefix = "__RSP_EXTONT_NAME__";
    const versionPrefix = "__RSP_EXTONT_VERSION__";
    if (!name?.startsWith(namePrefix) || !version?.startsWith(versionPrefix)) {
      throw new Error("Imported ontology is missing its name or version metadata.");
    }
    return {
      name: name.slice(namePrefix.length),
      version: version.slice(versionPrefix.length),
      terms: terms.map((term) => {
        const parts = term.split("__RSP_EXTONT_URL_DELIM__");
        if (parts.length !== 2 || !parts[0] || !parts[1]) {
          throw new Error(`Imported ontology term has no unique label/URI pair: ${term}`);
        }
        return { label: parts[0], uri: parts[1] };
      }),
    };
  }

  async editField(fieldName: string, index = 0): Promise<TinyMceEditor> {
    const fieldId = await resolveFieldId(this.page, fieldName, index, "editField");
    const editButton = this.page.locator(`#edit_${fieldId}`);
    const editorId = `rtf_${fieldId}`;
    const editorIframe = this.page.locator(`iframe#${editorId}_ifr`);
    // A status means the editor script is ready; clicks before that do nothing. Editing counts, hence not isLoaded().
    await this.page.locator("#status .state:visible").first().waitFor({ state: "visible" });
    await expect(async () => {
      if (!(await editorIframe.isVisible().catch(() => false)) && (await editButton.isVisible().catch(() => false))) {
        // A locked doc can resume edit mode mid-click; give up and let the retry find the editor.
        await editButton.click({ timeout: 5_000 });
      }
      await editorIframe.waitFor({ state: "visible", timeout: 10_000 });
    }).toPass({ timeout: 45_000 });
    return new TinyMceEditor(this.page, fieldId).waitForReady();
  }

  async getStructuredFieldValue(fieldName: string, index = 0): Promise<Locator> {
    const fieldId = await resolveFieldId(this.page, fieldName, index, "getStructuredFieldValue");

    const divRtf = this.page.locator(`#div_rtf_${fieldId}`);
    if ((await divRtf.count()) > 0) return divRtf;

    const choiceText = this.page.locator(`#choiceText_${fieldId}`);
    if ((await choiceText.count()) > 0) return choiceText;

    const radioText = this.page.locator(`#radioText_${fieldId}`);
    if ((await radioText.count()) > 0) return radioText;

    return this.page.locator(`#plainText_${fieldId}`);
  }

  async close(): Promise<void> {
    await Promise.all([
      this.page.waitForURL((url) => !url.pathname.includes("/editor/structuredDocument/")),
      this.toolbar.actions.closeLink.click(),
    ]);
    await waitForWorkspaceAnimations(this.page);
  }

  /**
   * Reopens the document in view mode. The server reopens a document in edit mode while this session
   * still holds its edit lock, and the editor's unload handler that releases it is unreliable (see
   * leaveWithoutSaving), so the lock is released here first.
   */
  async reload(): Promise<void> {
    await this.releaseEditLock(this.getId());
    await this.page.goto(this.page.url().split("?")[0]);
    await this.isLoaded();
  }

  /**
   * Leaves editing without an explicit Save; completed autosaves remain available for recovery.
   * documentEdit.js releases the edit lock with an async request from its unload handler, which
   * WebKit drops, so the lock is released here explicitly; reopening then doesn't depend on the browser.
   */
  async leaveWithoutSaving(): Promise<void> {
    const id = this.getId();
    const handleDialog = (dialog: Dialog): Promise<void> =>
      dialog.type() === "beforeunload" ? dialog.accept() : dialog.dismiss();
    this.page.on("dialog", handleDialog);
    try {
      await this.page.goto("/workspace");
      await this.page.waitForURL((url) => url.pathname === "/workspace");
    } finally {
      this.page.off("dialog", handleDialog);
    }
    await this.releaseEditLock(id);
  }

  private async releaseEditLock(id: number): Promise<void> {
    const response = await this.page.request.post("/workspace/editor/structuredDocument/ajax/unlockrecord", {
      form: { id: String(id) },
    });
    expect(response.ok(), `Releasing the edit lock returned HTTP ${response.status()}`).toBe(true);
  }

  async saveAsTemplate(templateName: string): Promise<void> {
    await this.toolbar.saveAsTemplateButton.click();
    const dialog = this.page.getByRole("dialog", { name: "Save Template" });
    await dialog.getByRole("textbox", { name: "Template Name" }).fill(templateName);
    await dialog.getByRole("button", { name: "OK" }).click();
    await dialog.waitFor({ state: "hidden" });
  }

  async openRecordInfo(): Promise<RecordInfoDialog> {
    return this.header.openRecordInfo();
  }

  async rename(newName: string): Promise<void> {
    await this.header.rename(newName);
  }

  async signWithoutWitness(password: string): Promise<void> {
    await this.toolbar.signButton.click();
    await this.signingDialog.waitForOpen();
    await this.signingDialog.signWithoutWitness(password);
  }

  async sign(password: string, witnessLabels: string[] = []): Promise<void> {
    await this.toolbar.signButton.click();
    const dialog = new SignDocumentDialogComponent(this.page);
    await dialog.waitUntilVisible();
    for (const label of witnessLabels) {
      await dialog.selectWitness(label);
    }
    await dialog.signWithPassword(password);
  }

  async witness(password: string): Promise<void> {
    await this.toolbar.witnessButton.click();
    const dialog = new WitnessDocumentDialogComponent(this.page);
    await dialog.waitUntilVisible();
    await dialog.witnessWithPassword(password);
  }

  /**
   * Submits an incorrect signing password; the Signing Document dialog stays open behind the resulting alert,
   * so the caller can dismiss the alert and retry with the correct password on the returned dialog.
   */
  async signExpectingInvalidPassword(
    password: string,
    witnessLabels: string[] = [],
  ): Promise<{ dialog: SignDocumentDialogComponent; alert: AppriseAlertComponent }> {
    await this.toolbar.signButton.click();
    const dialog = new SignDocumentDialogComponent(this.page);
    await dialog.waitUntilVisible();
    for (const label of witnessLabels) {
      await dialog.selectWitness(label);
    }
    const alert = await dialog.signWithPasswordExpectingInvalid(password);
    return { dialog, alert };
  }

  async declineWitness(password: string, reason: string): Promise<void> {
    await this.toolbar.witnessButton.click();
    const dialog = new WitnessDocumentDialogComponent(this.page);
    await dialog.waitUntilVisible();
    await dialog.declineWithPassword(password, reason);
  }

  /** Deletes via the document view's own Delete button; documentView.js confirms, then returns to the workspace. */
  async delete(): Promise<void> {
    await this.toolbar.actions.deleteButton.click();
    const confirm = new AppriseAlertComponent(this.page);
    await confirm.waitUntilVisible();
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/ajax/deleteStructuredDocument/")),
      confirm.confirmButton.click(),
    ]);
    expect(response.ok(), "The document delete request succeeds").toBe(true);
    await this.page.waitForURL(/\/workspace(\/\d+)?(\?.*)?$/);
  }

  get signedAwaitingWitnessStatus(): Locator {
    return this.page.locator("#signedAwaitingWitnessStatus");
  }

  /** Clicking a signed status banner shows the signer and witness details in a legacy jQuery toast (signature.tag). */
  async openSignatureStatusMessage(): Promise<Locator> {
    await this.signedStatus.first().click();
    return this.page.locator(".toast-container .toast-item").last();
  }

  /** Reveals signature.tag's hash list and returns the signed-content checksum label. */
  async showSignatureChecksum(): Promise<Locator> {
    await this.page.locator(".signatureHashesToggle", { hasText: "Show" }).click();
    return this.page.locator("#signatureHashesContainer .hashLabel").first();
  }

  /**
   * Returns the short-lived (3s) confirmation, which this legacy page renders outside the React alerts region.
   * Assert it immediately.
   */
  async verifySignatureChecksum(): Promise<Locator> {
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/ajax/currentContentHash/")),
      this.page.locator("#signatureHashesContainer").getByRole("button", { name: "Verify" }).click(),
    ]);
    expect(response.ok(), "The current content hash was fetched").toBe(true);
    return this.page.getByText("Current content matches the checksum from the time of signing.", { exact: true });
  }

  statusText(text: string): Locator {
    return this.page.getByText(text, { exact: true });
  }

  // Legacy JSP status banner
  get readOnlyStatus(): Locator {
    return this.page.locator("#viewAmberStatusReadPermission");
  }
}
