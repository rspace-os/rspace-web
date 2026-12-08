import type { Locator, Page } from "@playwright/test";

/** The legacy Fancytree file tree beside the document editor and notebook view. */
export class FileTreeBrowser {
  /** Fancytree marks selection with a class on each node's own span; it sets no accessible selected state. */
  readonly selectedNodes: Locator;

  constructor(private readonly page: Page) {
    this.selectedNodes = page.locator("#fancyTree span.fancytree-selected");
  }

  /** The node's own span, without those of its descendants; Fancytree renders the record ID as `data-id`. */
  selectedNode(recordId: number): Locator {
    return this.page.locator(`#fancyTree li[data-id="${recordId}"] > span.fancytree-selected`);
  }

  /**
   * Holds the tree's root-level response until `release` is called. Call before the page loads.
   * `requested` resolves once the browser has asked for the root level.
   */
  async holdRootLevel(): Promise<{ requested: Promise<void>; release: () => void }> {
    let release = () => {};
    const released = new Promise<void>((resolve) => {
      release = resolve;
    });
    let markRequested = () => {};
    const requested = new Promise<void>((resolve) => {
      markRequested = resolve;
    });
    await this.page.route("**/fileTree/ajax/filesInModel/", async (route) => {
      if (new URLSearchParams(route.request().postData() ?? "").get("dir") === "/") {
        markRequested();
        await released;
      }
      await route.continue();
    });
    return { requested, release };
  }
}
