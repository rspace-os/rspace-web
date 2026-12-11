import type { Locator, Page, Request } from "@playwright/test";
import { type HeldRequests, holdRequests } from "@/__tests__/e2e/responses";

function treeLevelDir(request: Request): string | null {
  if (!new URL(request.url()).pathname.endsWith("/fileTree/ajax/filesInModel/")) {
    return null;
  }
  return new URLSearchParams(request.postData() ?? "").get("dir");
}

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

  /** Holds the tree's root-level response. Call before the page loads. */
  holdRootLevel(): Promise<HeldRequests> {
    return holdRequests(this.page, (request) => treeLevelDir(request) === "/");
  }

  /** Holds the responses for every folder level below the root. Call before the page loads. */
  holdFolderLevels(): Promise<HeldRequests> {
    return holdRequests(this.page, (request) => {
      const dir = treeLevelDir(request);
      return dir !== null && dir !== "/";
    });
  }
}
