import { basename } from "node:path";
import { expect, type FrameLocator, type Locator, type Page } from "@playwright/test";
import {
  ChemistryFieldContent,
  OUTSIDE_FAKE_SELECTION,
} from "@/__tests__/e2e/components/document/ChemistryFieldContent";
import { ImageQuickToolbar } from "@/__tests__/e2e/components/document/ImageQuickToolbar";
import { StoichiometryDialogComponent } from "@/modules/stoichiometry/__tests__/pageObjects/StoichiometryDialogComponent";

export class TinyMceEditor {
  private readonly frame: FrameLocator;
  readonly body: Locator;
  readonly container: Locator;
  private readonly menubar: Locator;
  readonly editorId: string;
  readonly chemistry: ChemistryFieldContent;

  constructor(
    private readonly page: Page,
    readonly fieldId: string,
  ) {
    this.editorId = `rtf_${fieldId}`;
    this.frame = page.frameLocator(`iframe#${this.editorId}_ifr`);
    this.body = this.frame.locator("body#tinymce");
    // TinyMCE exposes stable classes but no semantic editor-container or menubar roles.
    this.container = page.locator("div.tox-tinymce").filter({ has: page.locator(`iframe#${this.editorId}_ifr`) });
    this.menubar = this.container.locator(".tox-menubar");
    this.chemistry = new ChemistryFieldContent(page, this.frame, this.container);
  }

  async waitForReady(): Promise<this> {
    await this.container.waitFor({ state: "visible" });
    await this.menubar.waitFor({ state: "visible" });
    return this;
  }

  async fill(text: string): Promise<void> {
    await this.waitForReady();
    // Firefox 157 leaves TinyMCE clean after fill() or insertText(), so nothing autosaves; typed keys register.
    await this.body.focus();
    await this.body.press("ControlOrMeta+A");
    // Delete explicitly so fill("") clears the field; typing nothing leaves the old content selected.
    await this.body.press("Delete");
    await this.body.pressSequentially(text);
  }

  /** Returns only after this edit has been accepted by the field autosave endpoint. */
  async fillAndWaitForAutosave(text: string): Promise<void> {
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => {
        if (!res.url().endsWith("/ajax/autosaveField")) return false;
        const data = new URLSearchParams(res.request().postData() ?? "");
        return data.get("fieldId") === this.fieldId && (data.get("dataValue") ?? "").includes(text);
      }),
      (async () => {
        await this.waitForReady();
        await this.body.press("ControlOrMeta+A");
        await this.body.pressSequentially(text);
        await this.page.locator(`#field-name-${this.fieldId}`).click();
      })(),
    ]);
    expect(response.ok()).toBe(true);
    expect(await response.json(), "The edited text was accepted by autosave").toMatchObject({ data: true });
  }

  /**
   * An entry of the open menu by its exact label. TinyMCE appends any keyboard shortcut to the
   * accessible name ("Undo Ctrl+Z"), so match the label text instead; "Save" must not match "Save...".
   */
  menuItem(label: string): Locator {
    const menu = this.page.getByRole("menu");
    const labelled = { has: this.page.getByText(label, { exact: true }) };
    return menu.getByRole("menuitem").filter(labelled).or(menu.getByRole("menuitemcheckbox").filter(labelled));
  }

  async closeMenu(): Promise<void> {
    await this.page.keyboard.press("Escape");
    await this.page.getByRole("menu").waitFor({ state: "hidden" });
  }

  get commentIcon(): Locator {
    return this.frame.getByRole("img", { name: "Comment link icon" });
  }

  get commentDialog(): Locator {
    return this.page.getByRole("dialog", { name: "Comments" });
  }

  /** Opens the comments dialog from the Insert menu and waits for its iframe to load. */
  async openCommentDialog(): Promise<FrameLocator> {
    await this.openMenu("Insert");
    await this.menuItem("Comment").click();
    await this.commentDialog.waitFor({ state: "visible" });
    const dialogFrame = this.commentDialog.frameLocator("iframe");
    await dialogFrame.getByRole("textbox", { name: "Enter a new comment:" }).waitFor({ state: "visible" });
    return dialogFrame;
  }

  /** Closes the comments dialog with its header Close button, which skips the cancel confirmation. */
  async closeCommentDialog(): Promise<void> {
    await this.commentDialog.getByRole("button", { name: "Close" }).click();
    await this.commentDialog.waitFor({ state: "hidden" });
  }

  /** Opens Insert > Comment and types the comment; the caller decides whether to add it. */
  async openNewComment(text: string): Promise<Locator> {
    const dialogFrame = await this.openCommentDialog();
    await dialogFrame.getByRole("textbox", { name: "Enter a new comment:" }).fill(text);
    return this.commentDialog;
  }

  async insertComment(text: string): Promise<void> {
    const dialog = await this.openNewComment(text);
    await dialog.getByRole("button", { name: "Add comment", exact: true }).click();
    await dialog.waitFor({ state: "hidden" });
    await this.commentIcon.waitFor({ state: "visible" });
  }

  /** Opens the comment thread of the existing comment marker; returns the dialog's frame. */
  async openExistingComment(): Promise<{ dialog: Locator; content: FrameLocator }> {
    await this.commentIcon.dblclick();
    const dialog = this.commentDialog;
    await dialog.waitFor({ state: "visible" });
    return { dialog, content: dialog.locator("iframe").contentFrame() };
  }

  get sketchImage(): Locator {
    return this.frame.locator("img.sketch");
  }

  /** Opens Insert > Sketch, or the existing sketch when there is one; returns the dialog. */
  async openSketch(): Promise<Locator> {
    if ((await this.sketchImage.count()) > 0) {
      await this.sketchImage.dblclick();
    } else {
      await this.openMenu("Insert");
      await this.menuItem("Sketch").click();
    }
    const dialog = this.page.getByRole("dialog", { name: "Sketch" });
    await dialog.waitFor({ state: "visible" });
    return dialog;
  }

  /** Inserts the sketch dialog's drawing and returns the annotations it saved. */
  async insertSketch(dialog: Locator): Promise<URLSearchParams> {
    const [request] = await Promise.all([
      this.page.waitForRequest((req) => req.url().includes("/image/ajax/saveSketch")),
      dialog.getByRole("button", { name: "Insert", exact: true }).click(),
    ]);
    await dialog.waitFor({ state: "hidden" });
    await this.sketchImage.waitFor({ state: "visible" });
    return new URLSearchParams(request.postData() ?? "");
  }

  async openMolarityCalculator(): Promise<Page> {
    await this.openMenu("Online Tools");
    await this.page.getByRole("menuitem", { name: "Sigma-Aldrich.com", exact: true }).hover();
    const [popup] = await Promise.all([
      this.page.waitForEvent("popup"),
      this.page.getByRole("menuitem", { name: "Normality & Molarity calculator", exact: true }).click(),
    ]);
    return popup;
  }

  /** Types each line followed by Enter, producing one <p> per line (unlike fill(), which doesn't). */
  async typeLines(lines: string[]): Promise<void> {
    await this.waitForReady();
    await this.body.click();
    for (const line of lines) {
      await this.body.pressSequentially(line);
      await this.body.press("Enter");
    }
  }

  async typeAtEnd(text: string): Promise<void> {
    await this.waitForReady();
    await this.body.locator("p").last().click();
    await this.body.press("Control+End");
    await this.body.pressSequentially(text);
  }

  async getText(): Promise<string> {
    return this.body.innerText();
  }

  async getEmbeddedIframeSrc(): Promise<string | null> {
    return this.frame.locator("iframe").first().getAttribute("src");
  }

  async clickToolbarButton(name: string): Promise<void> {
    await this.container.getByRole("button", { name }).click();
  }

  /**
   * Saves this field's content. Only applies when editing a single field inline on an
   * already-saved (view-mode) document — DocumentPage.editField() — where the Save
   * button lives in this field's own toolbar, not the document-level Save dropdown.
   */
  async save(): Promise<void> {
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/ajax/saveStructuredDocument")),
      this.clickToolbarButton("Save"),
    ]);
    if (!response.ok()) {
      throw new Error(`Saving field failed: ${response.status()} ${response.statusText()}`);
    }
  }

  async saveAndFinishEditing(): Promise<void> {
    const [response, refreshedFields] = await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/ajax/saveStructuredDocument")),
      this.page.waitForResponse((res) => res.url().includes("/ajax/getUpdatedFields")),
      this.page.locator(`#stopEdit_${this.fieldId}`).click(),
    ]);
    if (!response.ok()) {
      throw new Error(`Saving field failed: ${response.status()} ${response.statusText()}`);
    }
    if (!refreshedFields.ok()) {
      throw new Error(`Reloading saved fields failed: ${refreshedFields.status()} ${refreshedFields.statusText()}`);
    }
    // Save only commits what autosave stored, so an edit TinyMCE never registered still saves
    // successfully. The server lists fields only when the document changed after the page's
    // last-known modification date, which documentEdit.js never advances for text fields. So this
    // catches an unregistered first edit in a page session, not every later one.
    const { data } = (await refreshedFields.json()) as { data: Array<{ id: number }> | null };
    if (!(data ?? []).some(({ id }) => String(id) === this.fieldId)) {
      throw new Error(`Saving field ${this.fieldId} left the document unchanged since this page loaded`);
    }
    await this.container.waitFor({ state: "hidden" });
  }

  async openMenu(name: string): Promise<void> {
    await this.menubar.getByRole("menuitem", { name }).click();
  }

  async selectAll(): Promise<void> {
    await this.body.press("Control+a");
  }

  async insertImageAttachment(image: string | { name: string; mimeType: string; buffer: Buffer }): Promise<void> {
    const fileName = typeof image === "string" ? basename(image) : image.name;
    const uploadButton = this.container
      .getByRole("button", { name: "Insert file from computer" })
      .or(this.container.getByRole("button", { name: "Upload a file from your mobile device" }));
    const [chooser] = await Promise.all([this.page.waitForEvent("filechooser"), uploadButton.click()]);
    const [response] = await Promise.all([
      this.page.waitForResponse(
        (res) => res.request().method() === "POST" && new URL(res.url()).pathname === "/gallery/ajax/uploadFile/",
      ),
      chooser.setFiles(image),
    ]);
    if (!response.ok()) {
      throw new Error(`POST /gallery/ajax/uploadFile failed: ${response.status()} ${response.statusText()}`);
    }

    await this.body.getByRole("img", { name: `image ${fileName}` }).waitFor({ state: "visible" });
  }

  /** Drops files from the computer onto this editor's Gallery drop zone. */
  async dropFiles(files: { name: string; mimeType: string; buffer: Buffer }[]): Promise<void> {
    await this.waitForReady();
    await this.body.click();
    const dataTransfer = await this.page.evaluateHandle(
      (items) => {
        const transfer = new DataTransfer();
        for (const { name, mimeType, bytes } of items) {
          transfer.items.add(new File([new Uint8Array(bytes)], name, { type: mimeType }));
        }
        return transfer;
      },
      files.map(({ name, mimeType, buffer }) => ({ name, mimeType, bytes: [...buffer] })),
    );
    // The legacy drop zone is a jQuery-rendered overlay with no role or label.
    const editArea = this.container.locator(".tox-edit-area");
    await editArea.dispatchEvent("dragover", { dataTransfer });
    await editArea.locator(".drag-drop-gallery").dispatchEvent("drop", { dataTransfer });
  }

  get imageElement(): Locator {
    return this.frame.locator('img[src*="sourceType=IMAGE"]');
  }

  async getImageSourceIds(): Promise<string[]> {
    const srcs = await this.imageElement.evaluateAll((imgs) => imgs.map((img) => img.getAttribute("src") ?? ""));
    return srcs.map((src) => new URL(src, "http://localhost").searchParams.get("sourceId") ?? "");
  }

  async selectImage(): Promise<ImageQuickToolbar> {
    await this.imageElement.click();
    const toolbar = new ImageQuickToolbar(this.page);
    await toolbar.waitForOpen();
    return toolbar;
  }

  /** The inserted-but-not-yet-configured reaction table node, before any compound has been added. */
  get stoichiometryTablePlaceholder(): Locator {
    return this.frame.getByRole("button", { name: "Reaction Table" }).and(this.frame.locator(OUTSIDE_FAKE_SELECTION));
  }

  async insertStoichiometryTable(): Promise<StoichiometryDialogComponent> {
    await this.clickToolbarButton("Insert reaction table");
    const dialog = new StoichiometryDialogComponent(this.page);
    await dialog.waitForEditorReady();
    return dialog;
  }

  /** Inserts via the "/" insert-actions autocompleter rather than the toolbar button (RSDEV-874). */
  async insertStoichiometryTableViaSlashCommand(): Promise<StoichiometryDialogComponent> {
    await this.body.click();
    await this.body.pressSequentially("/stoichiometry");
    await this.page.locator(".tox-autocompleter").getByRole("menuitem", { name: "Stoichiometry Table" }).click();
    const dialog = new StoichiometryDialogComponent(this.page);
    await dialog.waitForEditorReady();
    return dialog;
  }

  async viewStoichiometryTable(): Promise<StoichiometryDialogComponent> {
    // Saved nodes render this text instead of the fresh placeholder's button role.
    await this.frame.getByText("Stoichiometry Table (no preview)", { exact: true }).click();
    const dialog = new StoichiometryDialogComponent(this.page);
    await this.page.getByRole("button", { name: "View stoichiometry", exact: true }).click();
    await dialog.waitForOpen();
    return dialog;
  }

  get attachmentIcon(): Locator {
    return this.frame.locator("img.attachmentIcon");
  }

  attachmentName(fileName: string): Locator {
    return this.frame.getByRole("link", { name: fileName, exact: true });
  }

  attachment(fileName: string): Locator {
    // Gallery attachments use a legacy non-editable wrapper without an accessible role.
    return this.body.locator(".attachmentDiv").filter({ has: this.attachmentName(fileName) });
  }

  /** The equation's own LaTeX source, read back from its `data-equation` attribute. */
  get equationSource(): Locator {
    return this.frame.locator(".rsEquation");
  }

  async insertEquation(latex: string): Promise<void> {
    await this.clickToolbarButton("Insert equation");
    await this.submitEquation(latex);
  }

  async editEquation(latex: string): Promise<void> {
    await this.equationSource.dblclick();
    await this.submitEquation(latex);
  }

  private async submitEquation(latex: string): Promise<void> {
    const dialog = this.page.getByRole("dialog", { name: "Equation Editor" });
    await dialog.waitFor({ state: "visible" });
    const dialogFrame = dialog.locator("iframe").contentFrame();
    await dialogFrame.getByRole("textbox", { name: "any simple or complex LaTeX" }).fill(latex);
    await dialogFrame.getByRole("button", { name: "Parse Equation" }).click();
    // Parsing loads MathJax asynchronously; Insert ignores a preview that is not ready.
    await dialogFrame.getByRole("img").waitFor({ state: "visible" });
    await dialog.getByRole("button", { name: "Insert", exact: true }).click();
    await dialog.waitFor({ state: "hidden" });
  }
}
