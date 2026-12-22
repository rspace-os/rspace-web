import { type Download, expect, type Locator, type Page } from "@playwright/test";
import { AddFilestoreDialog } from "@/__tests__/e2e/components/gallery/AddFilestoreDialog";
import { GalleryActionsMenu } from "@/__tests__/e2e/components/gallery/GalleryActionsMenu";
import { GalleryEditImageDialog } from "@/__tests__/e2e/components/gallery/GalleryEditImageDialog";
import { galleryEmptyStateLocator } from "@/__tests__/e2e/components/gallery/GalleryEmptyState";
import { GalleryInfoPanel } from "@/__tests__/e2e/components/gallery/GalleryInfoPanel";
import { GalleryMoveDialog } from "@/__tests__/e2e/components/gallery/GalleryMoveDialog";
import type { GallerySection } from "@/__tests__/e2e/components/gallery/GallerySidebar";
import { GallerySidebar } from "@/__tests__/e2e/components/gallery/GallerySidebar";
import { GallerySortMenu } from "@/__tests__/e2e/components/gallery/GallerySortMenu";
import { GalleryVersionHistoryDialog } from "@/__tests__/e2e/components/gallery/GalleryVersionHistoryDialog";
import { GalleryViewsMenu } from "@/__tests__/e2e/components/gallery/GalleryViewsMenu";
import { ShareDialog } from "@/__tests__/e2e/components/shared/ShareDialog";
import { extractPdfText } from "@/__tests__/e2e/pdf";
import { ArgosImportDialogComponent } from "@/modules/argos/__tests__/pageObjects/ArgosImportDialogComponent";
import { DMPAssistantImportDialogComponent } from "@/modules/dmpassistant/__tests__/pageObjects/DMPAssistantImportDialogComponent";
import { DMPOnlineImportDialogComponent } from "@/modules/dmponline/__tests__/pageObjects/DMPOnlineImportDialogComponent";
import { DMPToolImportDialogComponent } from "@/modules/dmptool/__tests__/pageObjects/DMPToolImportDialogComponent";
import { DSWImportDialogComponent } from "@/modules/dsw/__tests__/pageObjects/DSWImportDialogComponent";
import { BasePage } from "../BasePage";

export type { GallerySection };

export class GalleryPage extends BasePage {
  readonly path = "/gallery";

  readonly sidebar: GallerySidebar;
  readonly infoPanel: GalleryInfoPanel;
  readonly actions: GalleryActionsMenu;
  readonly views: GalleryViewsMenu;
  readonly sort: GallerySortMenu;
  readonly moveDialog: GalleryMoveDialog;
  readonly versionHistoryDialog: GalleryVersionHistoryDialog;
  readonly editImageDialog: GalleryEditImageDialog;
  readonly shareDialog: ShareDialog;
  readonly fileGrid: Locator;
  readonly searchInput: Locator;
  private readonly searchToggleButton: Locator;
  private readonly filesListingRegion: Locator;

  constructor(page: Page) {
    super(page);
    this.sidebar = new GallerySidebar(page);
    this.infoPanel = new GalleryInfoPanel(page);
    this.actions = new GalleryActionsMenu(page);
    this.views = new GalleryViewsMenu(page);
    this.sort = new GallerySortMenu(page);
    this.moveDialog = new GalleryMoveDialog(page);
    this.versionHistoryDialog = new GalleryVersionHistoryDialog(page);
    this.editImageDialog = new GalleryEditImageDialog(page);
    this.shareDialog = new ShareDialog(page);
    this.fileGrid = page.getByRole("grid", { name: "grid view of files" });
    this.searchInput = page.getByRole("textbox", { name: "Search current folder" });
    this.searchToggleButton = page.getByRole("button", { name: "Search this folder" });
    this.filesListingRegion = page.getByRole("region", { name: "files listing", exact: true });
  }

  override async open(folderId?: string | number): Promise<void> {
    await this.page.goto(folderId !== undefined ? `${this.path}/${folderId}` : this.path);
  }

  async openFile(fileId: string | number): Promise<void> {
    await this.page.goto(`${this.path}/item/${fileId}`);
  }

  get emptyState(): Locator {
    return galleryEmptyStateLocator(this.filesListingRegion);
  }

  /**
   * Waits for the listing, then normalises to Grid view, which every file helper here addresses.
   * An empty section renders the same empty state in every view and is left as it is.
   */
  async isLoaded(): Promise<void> {
    await this.filesListingRegion.waitFor({ state: "visible" });
    await this.fileGrid
      .or(this.page.getByRole("tree"))
      .or(this.page.getByRole("region", { name: "Carousel view of files" }))
      .or(this.emptyState)
      .first()
      .waitFor({ state: "visible" });
    if (await this.fileGrid.isVisible().catch(() => false)) {
      return;
    }
    await this.views.switchToGridOrEmpty();
  }

  async openSection(section: GallerySection): Promise<void> {
    // Always click: on small viewports that also closes the drawer. Re-selecting the section
    // already shown doesn't refetch its listing, so only a change must produce a response.
    if (await this.sidebar.isSelected(section)) {
      await this.sidebar.openSection(section);
    } else {
      const [response] = await Promise.all([
        this.page.waitForResponse((res) => res.url().includes("/gallery/getUploadedFiles")),
        this.sidebar.openSection(section),
      ]);
      if (!response.ok()) {
        throw new Error(`Loading the ${section} section failed: ${response.status()} ${response.statusText()}`);
      }
    }
    await this.isLoaded();
  }

  async openFilestoresSection(): Promise<void> {
    await this.open();
    await this.isLoaded();
    await this.sidebar.openSection("Filestores");
    await this.fileGrid
      .or(this.filesListingRegion.getByRole("status").filter({ hasText: "Add a filestore in the Create menu." }))
      .waitFor({ state: "visible" });
  }

  async openInSection(section: GallerySection): Promise<void> {
    await this.open();
    await this.isLoaded();
    await this.openSection(section);
  }

  fileCell(name: string): Locator {
    return this.fileGrid.getByRole("gridcell", { name, exact: true });
  }

  async waitForFile(name: string, options?: { timeout?: number }): Promise<void> {
    await this.fileCell(name).waitFor({ state: "visible", timeout: options?.timeout });
  }

  async selectFile(name: string): Promise<void> {
    const cell = this.fileCell(name);
    await expect(async () => {
      await cell.click();
      await expect(cell).toHaveAttribute("aria-selected", "true", { timeout: 1_000 });
    }).toPass({ timeout: 15_000 });
    await this.infoPanel.waitUntilSelected(name);
  }

  async selectMultiple(names: [string, ...string[]]): Promise<void> {
    const [first, ...rest] = names;
    await this.fileCell(first).click();
    for (const name of rest) {
      await this.fileCell(name).click({ modifiers: ["ControlOrMeta"] });
    }
  }

  async openFolder(name: string): Promise<void> {
    await this.fileCell(name).dblclick();
    await this.isLoaded();
  }

  async openFilestore(name: string): Promise<void> {
    await this.fileCell(name).dblclick();
    await this.waitForBreadcrumb(name);
  }

  /**
   * Forced: a filestore's folders have no id, so they can't be dragged and dnd-kit marks them
   * aria-disabled. Don't force on filestores: a closing menu can still cover them.
   */
  async openFilestoreFolder(name: string): Promise<void> {
    await this.waitForFile(name);
    await this.fileCell(name).dblclick({ force: true });
    await this.waitForBreadcrumb(name);
  }

  private async waitForBreadcrumb(name: string): Promise<void> {
    await this.page
      .getByRole("navigation", { name: "Breadcrumbs" })
      .getByRole("button", { name, exact: true })
      .waitFor({ state: "visible" });
  }

  async itemsCount(): Promise<number> {
    return this.fileGrid.getByRole("gridcell").count();
  }

  async createFolder(name: string): Promise<void> {
    await this.sidebar.clickCreate();
    await this.page.getByRole("menuitem", { name: "New Folder" }).click();
    await this.submitNameDialog("New Folder", "Create", name);
    await this.waitForFile(name);
    await this.sidebar.waitUntilDismissed();
  }

  async renameSelectedTo(newName: string): Promise<void> {
    await this.actions.open();
    await this.actions.clickAction("Rename");
    await this.submitNameDialog("Rename", "Rename", newName);
  }

  async moveSelectedTo(destinationFolder: string): Promise<void> {
    await this.actions.open();
    await this.actions.clickAction("Move");
    await this.moveDialog.waitForOpen();
    await this.moveDialog.moveTo(destinationFolder);
  }

  async downloadSelected(): Promise<Download> {
    await this.actions.open();
    const [download] = await Promise.all([
      this.page.waitForEvent("download"),
      this.actions.menuItem("Download").click(),
    ]);
    return download;
  }

  /** Selects the named file, downloads it, and reads its PDF text content, page by page. */
  async downloadAndExtractText(fileName: string): Promise<string> {
    await this.selectFile(fileName);
    const download = await this.downloadSelected();
    const path = await download.path();
    if (!path) {
      throw new Error(`Download of "${fileName}" did not save to a local path.`);
    }
    return extractPdfText(path);
  }

  /** Uploads through Create > Upload Files into the open folder, which may be a filestore folder. */
  async uploadFile(file: { name: string; mimeType: string; buffer: Buffer }): Promise<void> {
    await this.sidebar.clickCreate();
    const [fileChooser] = await Promise.all([
      this.page.waitForEvent("filechooser"),
      this.page.getByRole("menuitem", { name: "Upload Files" }).click(),
    ]);
    await fileChooser.setFiles(file);
    await this.waitForFile(file.name);
    await this.sidebar.waitUntilDismissed();
  }

  async uploadNewVersionOfSelected(filePath: string): Promise<void> {
    await this.actions.open();
    const fileChooserPromise = this.page.waitForEvent("filechooser");
    await this.actions.clickAction("Upload New Version");
    const fileChooser = await fileChooserPromise;
    const [response] = await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/gallery/ajax/uploadFile")),
      fileChooser.setFiles(filePath),
    ]);
    if (!response.ok()) {
      throw new Error(`POST /gallery/ajax/uploadFile failed: ${response.status()} ${response.statusText()}`);
    }
  }

  async openVersionHistoryForSelected(): Promise<void> {
    await this.actions.open();
    await this.actions.clickAction("View Version History");
    await this.versionHistoryDialog.waitForOpen();
  }

  async openEditImageForSelected(): Promise<void> {
    await this.actions.open();
    await this.actions.clickAction("Edit");
    await this.editImageDialog.waitForOpen();
  }

  private async submitNameDialog(heading: string, submitButton: string, value: string): Promise<void> {
    const dialog = this.page.getByRole("dialog").filter({ has: this.page.getByRole("heading", { name: heading }) });
    await dialog.getByRole("textbox", { name: "Name" }).fill(value);
    // The submit response only confirms the mutation; the grid itself only updates once
    // the listing's own follow-up refetch (a separate request) completes.
    const [response] = await Promise.all([
      this.page.waitForResponse(
        (res) => res.url().includes("/ajax/createFolder") || res.url().includes("/ajax/rename"),
      ),
      this.page.waitForResponse((res) => res.url().includes("/gallery/getUploadedFiles")),
      dialog.getByRole("button", { name: submitButton, exact: true }).click(),
    ]);
    if (!response.ok()) {
      throw new Error(`${heading} submission failed: ${response.status()} ${response.statusText()}`);
    }
    await dialog.waitFor({ state: "hidden" });
  }

  async searchByName(name: string): Promise<void> {
    if (!(await this.searchInput.isVisible().catch(() => false))) {
      await this.searchToggleButton.click();
    }
    await this.searchInput.fill(name);
  }

  async openAddFilestoreDialog(): Promise<AddFilestoreDialog> {
    return this.openCreateMenuImport("Add a Filestore", AddFilestoreDialog);
  }

  /** Opens the Create menu, clicks the named import menu item, then waits for its dialog to open. */
  private async openCreateMenuImport<T extends { waitForOpen(): Promise<void> }>(
    menuItemName: string,
    DialogCtor: new (page: Page) => T,
    exact = true,
  ): Promise<T> {
    await this.sidebar.createButton.click();
    await this.page.getByRole("menuitem", { name: menuItemName, exact }).click();
    const dialog = new DialogCtor(this.page);
    await dialog.waitForOpen();
    return dialog;
  }

  /**
   * Finds all DSW items by the alias-independent suffix of their accessible name.
   * Playwright uses substring matching because each name starts with its connection alias.
   */
  dswImportMenuItems(): Locator {
    return this.page.getByRole("menuitem", { name: "DSW / FAIR Wizard" });
  }

  mountedCreateMenu(): Locator {
    return this.page.getByRole("menu", { name: "Create", exact: true, includeHidden: true });
  }

  async openCreateMenu(): Promise<void> {
    await this.sidebar.ensureOpen();
    await this.sidebar.createButton.click();
    await this.page.getByRole("menu", { name: "Create", exact: true }).waitFor({ state: "visible" });
  }

  /** Requires an open Create menu. */
  async clickDSWImport(alias: string): Promise<DSWImportDialogComponent> {
    await this.page.getByRole("menuitem", { name: `${alias} DSW / FAIR Wizard` }).click();
    const dialog = new DSWImportDialogComponent(this.page);
    await dialog.waitForOpen();
    return dialog;
  }

  async openDMPToolImport(): Promise<DMPToolImportDialogComponent> {
    return this.openCreateMenuImport("DMPTool", DMPToolImportDialogComponent);
  }

  async openDMPAssistantImport(): Promise<DMPAssistantImportDialogComponent> {
    return this.openCreateMenuImport("DMP Assistant", DMPAssistantImportDialogComponent);
  }

  async openDMPOnlineImport(): Promise<DMPOnlineImportDialogComponent> {
    return this.openCreateMenuImport("DMPonline", DMPOnlineImportDialogComponent);
  }

  async openArgosImport(): Promise<ArgosImportDialogComponent> {
    return this.openCreateMenuImport("Argos", ArgosImportDialogComponent);
  }
}
