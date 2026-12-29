import { lighten } from "@mui/material/styles";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, test, vi } from "vitest";
import { page, server, userEvent } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { emulateReducedMotion, expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { SELECTED_OR_FOCUS_BLUE } from "../common";
import {
  BunchOfImages,
  mkStoryImage,
  NestedFoldersWithImageFile,
  type StoryListingController,
} from "./MainPanel.story";
import { MainPanelPage } from "./pageObjects/MainPanelPage";

/*
 * CLIPBOARD: Clipboard APIs require a browser permission grant that is not
 * available in Vitest browser mode. We stub `navigator.clipboard.writeText`
 * before each test that needs it, capture the written value in a local
 * variable, and assert on it. The stub is restored in afterEach.
 *
 * MODIFIER CLICKS: Use `locator.click({ modifiers: [...] })` — the
 * `userEvent.keyboard` pointer-hold form is unreliable (vitest-browser #7007).
 *
 * ANIMATIONS: `page.evaluate(() => document.getAnimations()...)` becomes a
 * direct `document.getAnimations()` call wrapped in `expect.poll` (tests run
 * in-browser so there is no page-eval indirection needed).
 *
 * KEYBOARD: `page.keyboard.press("Shift+ArrowRight")` becomes
 * `userEvent.keyboard("{Shift>}{ArrowRight}{/Shift}")`.
 *
 * REDUCED MOTION (axe test): `page.emulateMedia` is CDP-only. We emulate via
 * CDP on Chromium so the cards render at their final opacity immediately.
 * On Firefox/WebKit CDP is unavailable; the media emulation step is skipped
 * but the axe scan still runs.
 */

const panel = new MainPanelPage();

/*
 * RENDER COUNTING: in grid view every FileCard renders exactly one Avatar (the
 * thumbnail) and nothing else on screen does, so wrapping Avatar with a counter
 * counts card renders. Each Avatar instance records the name of the card it
 * sits in, so renders can be counted per card. The page runs under StrictMode,
 * so each card render counts twice. The Avatar is a child of the memoised card
 * body, so this counts body renders. Every card shell calls dnd-kit's
 * `useDraggable` once per render, and in grid view nothing else does, so
 * wrapping it counts shell renders.
 */
const cardRenders = vi.hoisted(() => ({
  count: 0,
  byInstance: new Map<string, number>(),
  cardOfInstance: new Map<string, string>(),
  reset() {
    this.count = 0;
    this.byInstance.clear();
  },
  byCard(): Map<string, number> {
    const result = new Map<string, number>();
    for (const [instance, renders] of this.byInstance) {
      const card = this.cardOfInstance.get(instance) ?? "unknown";
      result.set(card, (result.get(card) ?? 0) + renders);
    }
    return result;
  },
}));
const shellRenders = vi.hoisted(() => ({ count: 0 }));
vi.mock("@dnd-kit/core", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@dnd-kit/core")>();
  return {
    ...actual,
    useDraggable: (...args: Parameters<typeof actual.useDraggable>) => {
      shellRenders.count++;
      return actual.useDraggable(...args);
    },
  };
});
vi.mock("@mui/material/Avatar", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@mui/material/Avatar")>();
  const { createElement, forwardRef, useId } = await import("react");
  const Real = actual.default;
  const Counting = forwardRef<HTMLDivElement, React.ComponentProps<typeof Real>>((props, ref) => {
    const instance = useId();
    cardRenders.count++;
    cardRenders.byInstance.set(instance, (cardRenders.byInstance.get(instance) ?? 0) + 1);
    const recordCard = (node: HTMLDivElement | null) => {
      const name = node?.closest('[role="gridcell"]')?.textContent?.match(/Image\d+\.jpg|Folder\d+/)?.[0];
      if (name) cardRenders.cardOfInstance.set(instance, name);
      if (typeof ref === "function") ref(node);
      else if (ref) ref.current = node;
    };
    return createElement(Real, { ...props, ref: recordCard });
  });
  return { ...actual, default: Counting };
});

// ── Clipboard stub ────────────────────────────────────────────────────────────
// Shared state for stub; populated only during clipboard tests.
let capturedClipboardText: string | null = null;
let originalWriteText: typeof navigator.clipboard.writeText | null = null;

function installClipboardStub(): void {
  capturedClipboardText = null;
  originalWriteText = navigator.clipboard.writeText.bind(navigator.clipboard);
  navigator.clipboard.writeText = (text: string) => {
    capturedClipboardText = text;
    return Promise.resolve();
  };
}

function uninstallClipboardStub(): void {
  if (originalWriteText !== null) {
    navigator.clipboard.writeText = originalWriteText;
    originalWriteText = null;
  }
  capturedClipboardText = null;
}

// ── Per-suite MSW handlers ─────────────────────────────────────────────────────

/*
 * When the TreeView expands the Outer folder (id=1), it calls
 * `useGalleryListing` which fetches `/gallery/getUploadedFiles?currentFolderId=1&...`.
 *
 * Registered via `worker.use(...)`, which always takes priority over the
 * default `/gallery/getUploadedFiles` wildcard catch-all from
 * `galleryAppShellHandlers()` in browserMocks.ts, regardless of registration
 * order.
 */
function outerFolderListingHandler() {
  return http.get("/gallery/getUploadedFiles", ({ request }) => {
    const url = new URL(request.url);
    if (url.searchParams.get("currentFolderId") === "1") {
      return HttpResponse.json({
        data: {
          items: {
            totalHits: 1,
            totalPages: 1,
            results: [
              {
                id: 2,
                oid: { idString: "GF2" },
                name: "Inner folder",
                ownerName: "user1",
                description: null,
                creationDate: 1672531200,
                modificationDate: 1672531200,
                type: "Folder",
                extension: null,
                thumbnailId: null,
                size: 12345,
                version: 1,
                originalImageOid: { idString: "GF2" },
              },
            ],
          },
          parentId: 1,
        },
        error: null,
        success: true,
        errorMsg: null,
      });
    }
    // Let other handlers (including the galleryAppShellHandlers catch-all) handle it.
    return undefined;
  });
}

/*
 * This suite pins the viewport to 1280×720 (see beforeEach). The viewport is a
 * property of the shared browser instance, not of this file's iframe, so it
 * would otherwise leak to whichever spec file runs next and skew its layout-
 * dependent assertions. Capture the original size once and restore it after the
 * suite so file ordering cannot make another suite flaky.
 */
let originalViewport: { width: number; height: number } | undefined;
beforeAll(() => {
  originalViewport = { width: window.innerWidth, height: window.innerHeight };
});
afterAll(async () => {
  if (originalViewport) {
    await page.viewport(originalViewport.width, originalViewport.height);
  }
});

beforeEach(async () => {
  /*
   * Pin the viewport to 1280×720 for consistent grid column counts. The grid
   * computes its column count from the MUI breakpoint of the window width
   * (`cols = 12 / cardWidth[viewportSize]`): at 1280 the breakpoint is "lg" →
   * 4 columns, which is what the rectangular shift-range selection expectations
   * below assume. Browser mode's default viewport is wider ("xl" → 6 columns),
   * which would change the selected region. Other test files do not set a
   * viewport, so this is scoped to MainPanel.
   */
  await page.viewport(1280, 720);

  worker.use(outerFolderListingHandler());
});

afterEach(() => {
  uninstallClipboardStub();
  cleanup();
});

describe("MainPanel", () => {
  test("Should have no axe violations", async () => {
    render(<NestedFoldersWithImageFile />);

    // Wait for the grid to appear before running the axe scan.
    await expect.element(panel.gridCell("Outer folder")).toBeVisible();

    /*
     * FileCards fade in with a per-card staggered transitionDelay. axe's
     * color-contrast check trips if it scans mid-fade, when a card is at a low
     * opacity and therefore low contrast. Snap every running transition/
     * animation to its end so the cards sit at their final opacity before the
     * scan. This is deterministic and works on every engine, unlike CDP
     * `prefers-reduced-motion` emulation, which is Chromium-only and so left
     * WebKit/Firefox scanning a mid-fade frame (intermittently, under slower CI).
     */
    for (const animation of document.getAnimations()) {
      try {
        animation.finish();
      } catch {
        // Indefinite/infinite animations cannot be finished; ignore them.
      }
    }

    await expectNoAxeViolations();
  });

  describe("breadcrumbs", () => {
    test("The root of the gallery section", async () => {
      render(<NestedFoldersWithImageFile />);
      await expect.element(panel.gridCell("Outer folder")).toBeVisible();

      const items = panel.breadcrumbItems();
      await expect.poll(() => items.elements().length).toBe(1);
      await expect.element(items.nth(0)).toHaveTextContent("Images");
    });

    test("A outer folder is opened", async () => {
      render(<NestedFoldersWithImageFile />);
      await panel.dblClickFile("Outer folder");
      await expect.element(panel.gridCell("Inner folder")).toBeVisible();

      const items = panel.breadcrumbItems();
      await expect.poll(() => items.elements().length).toBe(2);
      await expect.element(items.nth(0)).toHaveTextContent("Images");
      await expect.element(items.nth(1)).toHaveTextContent("Outer folder");
    });

    test("Selecting the inner folder alters the breadcrumbs", async () => {
      render(<NestedFoldersWithImageFile />);
      await expect.element(panel.gridCell("Outer folder")).toBeVisible();

      await panel.switchToTreeView();

      // Expand the outer folder in the tree view
      await expect.element(panel.treeItem("Outer folder")).toBeVisible();
      await panel.expandTreeItem("Outer folder");
      await expect.element(panel.treeItem("Inner folder")).toBeVisible();

      // Select the inner folder
      await panel.selectTreeItem("Inner folder");

      // Breadcrumbs should show Images > Outer folder
      const items = panel.breadcrumbItems();
      await expect.poll(() => items.elements().length).toBe(2);
      await expect.element(items.nth(0)).toHaveTextContent("Images");
      await expect.element(items.nth(1)).toHaveTextContent("Outer folder");
    });

    test("Tapping the root gallery section breadcrumb works as a link", async () => {
      render(<NestedFoldersWithImageFile />);
      await panel.dblClickFile("Outer folder");
      await expect.element(panel.gridCell("Inner folder")).toBeVisible();

      await panel.breadcrumbButton("Images").click();

      // Root gallery section is returned to
      const items = panel.breadcrumbItems();
      await expect.poll(() => items.elements().length).toBe(1);
      await expect.element(panel.breadcrumbButton("Images")).toHaveTextContent("Images");
      await expect.element(panel.gridCell("Outer folder")).toBeVisible();
    });

    test("Tapping the outer folder breadcrumb works as a link", async () => {
      render(<NestedFoldersWithImageFile />);
      await panel.dblClickFile("Outer folder");
      await expect.element(panel.gridCell("Inner folder")).toBeVisible();
      await panel.dblClickFile("Inner folder");

      // Wait for breadcrumbs to update to show two items after navigating into inner folder
      await vi.waitFor(
        () => {
          const items = panel.breadcrumbItems().elements();
          if (items.length < 2) throw new Error("Breadcrumbs not updated to 2 items yet");
        },
        { timeout: 5000, interval: 50 },
      );

      await panel.breadcrumbButton("Outer folder").click();

      // Should be back to outer folder showing two breadcrumb items
      const items = panel.breadcrumbItems();
      await expect.poll(() => items.elements().length).toBe(2);
      await expect.element(panel.breadcrumbButton("Images")).toHaveTextContent("Images");
      await expect.element(panel.breadcrumbButton("Outer folder")).toHaveTextContent("Outer folder");
    });
  });

  describe("Copy-to-clipboard button and tree-view", () => {
    /*
     * Clipboard tests use a JS stub — no browser permissions needed, and the
     * tests run on all browsers (no webkit skip).
     */

    test("Nothing is selected — clipboard contains the gallery-section link", async () => {
      installClipboardStub();
      render(<NestedFoldersWithImageFile />);
      await expect.element(panel.gridCell("Outer folder")).toBeVisible();

      await panel.switchToTreeView();
      await expect.element(panel.treeItem("Outer folder")).toBeVisible();
      await panel.expandTreeItem("Outer folder");
      await expect.element(panel.treeItem("Inner folder")).toBeVisible();

      await panel.copyToClipboardButton.click();
      await expect.element(panel.clipboardSuccessAlert()).toBeVisible();

      expect(capturedClipboardText).toContain("?mediaType=Images");
    });

    test("A outer folder is selected — clipboard contains the gallery-section link", async () => {
      installClipboardStub();
      render(<NestedFoldersWithImageFile />);
      await expect.element(panel.gridCell("Outer folder")).toBeVisible();

      await panel.switchToTreeView();
      await expect.element(panel.treeItem("Outer folder")).toBeVisible();
      await panel.expandTreeItem("Outer folder");
      await expect.element(panel.treeItem("Inner folder")).toBeVisible();

      await panel.selectTreeItem("Outer folder");

      await panel.copyToClipboardButton.click();
      await expect.element(panel.clipboardSuccessAlert()).toBeVisible();

      expect(capturedClipboardText).toContain("?mediaType=Images");
    });

    test("The inner folder is selected — clipboard contains a link to the file's parent folder", async () => {
      installClipboardStub();
      render(<NestedFoldersWithImageFile />);
      await expect.element(panel.gridCell("Outer folder")).toBeVisible();

      await panel.switchToTreeView();
      await expect.element(panel.treeItem("Outer folder")).toBeVisible();
      await panel.expandTreeItem("Outer folder");
      await expect.element(panel.treeItem("Inner folder")).toBeVisible();

      await panel.selectTreeItem("Inner folder");

      await panel.copyToClipboardButton.click();
      await expect.element(panel.clipboardSuccessAlert()).toBeVisible();

      /*
       * When the user selects a file inside a folder when using tree view, and
       * the breadcrumbs update to show the path to the selected file, the adjacent
       * copy button should refer to the parent folder of the selected file and not
       * the current root folder.
       */
      expect(capturedClipboardText).toContain("/gallery/1");
    });
  });

  /*
   * The small-viewport drawer is hidden by CSS at `md` (900px) and above. It
   * must not also render there, or every selection renders the whole Info
   * panel twice.
   */
  describe("Info panel", () => {
    test("renders one copy of the Info panel on a large viewport", async () => {
      render(<BunchOfImages />);
      await panel.clickFile("Image0.jpg");

      await expect.element(panel.infoPanel.getByRole("heading", { name: "Linked Documents" })).toBeVisible();
      await expect.poll(() => panel.linkedDocumentsHeadingsIncludingHidden.elements()).toHaveLength(1);
    });

    test("opens the drawer on a small viewport", async () => {
      await page.viewport(600, 800);
      render(<BunchOfImages />);
      await panel.clickFile("Image0.jpg");

      await expect.element(panel.infoPanelDrawerToggle).toHaveAttribute("aria-expanded", "false");
      await panel.infoPanelDrawerToggle.click();

      await expect.element(panel.infoPanelDrawerToggle).toHaveAttribute("aria-expanded", "true");
      await expect.element(panel.infoPanel.getByRole("heading", { name: "Linked Documents" })).toBeVisible();
    });

    test("removes the open drawer when the viewport grows past md", async () => {
      await page.viewport(600, 800);
      render(<BunchOfImages />);
      await panel.clickFile("Image0.jpg");
      await panel.infoPanelDrawerToggle.click();
      await expect.element(panel.infoPanelDrawerToggle).toHaveAttribute("aria-expanded", "true");
      await panel.infoPanel.getByRole("textbox").last().click();

      await page.viewport(1280, 720);

      await expect.element(panel.infoPanelDrawerToggle).not.toBeInTheDocument();
      await expect.element(panel.infoPanel.getByRole("heading", { name: "Linked Documents" })).toBeVisible();
      await expect.poll(() => panel.linkedDocumentsHeadingsIncludingHidden.elements()).toHaveLength(1);
      expect(document.body.style.overflow).not.toBe("hidden");
      // Focus must not be left on a node removed with the drawer.
      expect(document.activeElement?.isConnected).toBe(true);
      await userEvent.tab();
      expect(document.activeElement?.isConnected).toBe(true);
      expect(document.activeElement).not.toBe(document.body);
    });

    test("keeps an unsaved name edit in the large panel when the viewport crosses md and back", async () => {
      render(<BunchOfImages />);
      await panel.clickFile("Image0.jpg");
      const nameField = panel.infoPanel.getByRole("textbox").first();
      // Focusing the field first lets its focus handler drop the extension before the edit.
      await nameField.click();
      await nameField.fill("Renamed");

      await page.viewport(600, 800);
      await expect.element(panel.infoPanelDrawerToggle).toHaveAttribute("aria-expanded", "false");
      await page.viewport(1280, 720);

      await expect.element(nameField).toHaveValue("Renamed");
      await expect.poll(() => panel.linkedDocumentsHeadingsIncludingHidden.elements()).toHaveLength(1);
    });
  });

  describe("Grid view", () => {
    describe("Selection", () => {
      test("When a file is tapped, it should become selected", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");

        await assertSelection(["Image0.jpg"]);
      });

      test("Ctrl-clicking on a second file, adds it to the selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image1.jpg", {
          modifiers: ["ControlOrMeta"],
        });

        await assertSelection(["Image0.jpg", "Image1.jpg"]);
      });

      test("Shift-clicking on a second file selects the region", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image5.jpg", { modifiers: ["Shift"] });

        await assertSelection(["Image0.jpg", "Image1.jpg", "Image4.jpg", "Image5.jpg"]);
      });

      test("Shift-clicking a second time modifies the selection based on the first click", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image1.jpg")).toBeVisible();

        await panel.clickFile("Image1.jpg");
        await panel.clickFile("Image6.jpg", { modifiers: ["Shift"] });
        await panel.clickFile("Image7.jpg", { modifiers: ["Shift"] });

        await assertSelection(["Image1.jpg", "Image2.jpg", "Image3.jpg", "Image5.jpg", "Image6.jpg", "Image7.jpg"]);

        await panel.clickFile("Image4.jpg", { modifiers: ["Shift"] });

        await assertSelection(["Image0.jpg", "Image1.jpg", "Image4.jpg", "Image5.jpg"]);
      });

      test("Ctrl-clicking an unselected file after shift-clicking several files should expand the selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image5.jpg", { modifiers: ["Shift"] });
        await panel.clickFile("Image6.jpg", { modifiers: ["ControlOrMeta"] });

        await assertSelection(["Image0.jpg", "Image1.jpg", "Image4.jpg", "Image5.jpg", "Image6.jpg"]);
      });

      test("Ctrl-clicking a selected file after shift-clicking several files should reduce the selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image5.jpg", { modifiers: ["Shift"] });
        await panel.clickFile("Image1.jpg", { modifiers: ["ControlOrMeta"] });

        await assertSelection(["Image0.jpg", "Image4.jpg", "Image5.jpg"]);
      });

      test("Pressing an arrow key moves the selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await pressKey("ArrowRight");

        await assertSelection(["Image1.jpg"]);
      });

      test("Pressing ArrowRight on the last card of a row leaves the selection and tab stop on it", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image3.jpg")).toBeVisible();

        // Image3 ends the first row of four.
        await panel.clickFile("Image3.jpg");
        await pressKey("ArrowRight");

        await assertSelection(["Image3.jpg"]);
        await expect.poll(() => document.activeElement).toBe(card("Image3.jpg"));
        expect(filesGrid().querySelectorAll('[tabindex="0"]')).toHaveLength(1);
      });

      test("Pressing an arrow key after selecting multiple files with ctrl moves the selection relative to the second selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image1.jpg", { modifiers: ["ControlOrMeta"] });
        await pressKey("ArrowRight");

        await assertSelection(["Image2.jpg"]);
      });

      test("Pressing an arrow key after selecting multiple files with shift moves the selection relative to the second selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image1.jpg", { modifiers: ["Shift"] });
        await pressKey("ArrowRight");

        await assertSelection(["Image2.jpg"]);
      });

      test("Pressing shift-arrow key after selecting multiple files with ctrl expands the selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image1.jpg", { modifiers: ["ControlOrMeta"] });
        await assertSelection(["Image0.jpg", "Image1.jpg"]);

        await pressKey("Shift+ArrowRight");

        await assertSelection(["Image0.jpg", "Image1.jpg", "Image2.jpg"]);
      });

      test("Pressing shift-arrow key after selecting multiple files with shift expands the selection", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image1.jpg", { modifiers: ["Shift"] });
        await assertSelection(["Image0.jpg", "Image1.jpg"]);

        await pressKey("Shift+ArrowRight");

        await assertSelection(["Image0.jpg", "Image1.jpg", "Image2.jpg"]);
      });

      test("Shift-arrowing a second time modifies the selection based on the first click", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image1.jpg")).toBeVisible();

        await panel.clickFile("Image1.jpg");
        await pressKey("Shift+ArrowRight");
        await assertSelection(["Image1.jpg", "Image2.jpg"]);

        await pressKey("Shift+ArrowLeft");
        await pressKey("Shift+ArrowLeft");
        await assertSelection(["Image0.jpg", "Image1.jpg"]);
      });

      test("The name of a selected file has a background colour", async () => {
        render(<BunchOfImages />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();

        // Before selection: unselected colours
        const nameEl = panel.gridCell("Image0.jpg").getByRole("paragraph");
        await expect.element(nameEl).toHaveStyle({ color: "rgb(75, 71, 77)" });
        await expect.element(nameEl).toHaveStyle({ backgroundColor: "rgba(0, 0, 0, 0)" });

        // After selecting Image0.jpg: selected colours
        await panel.clickFile("Image0.jpg");
        await expect.element(nameEl).toHaveStyle({ color: "rgb(38, 75, 88)" });
        await expect.element(nameEl).toHaveStyle({ backgroundColor: "rgb(147, 198, 240)" });

        /*
         * This is done to ensure that we are not using colour alone to indicate
         * selection. The border colour changes to indicate selection but it is
         * possible that this will be imperceptable to some users. The background
         * and text colours of the file name, however, completely switch places
         * which should suffice.
         */
      });
    });

    describe("Re-rendering", () => {
      beforeEach(() => {
        cardRenders.reset();
      });

      test("a selection click re-renders only the cards whose selected or tab-stop state changed", async () => {
        await renderGrid([1, 3]);
        await panel.clickFile("Image5.jpg");
        await assertSelection(["Image5.jpg"]);
        await waitForCardRendersToSettle();
        cardRenders.reset();
        const shellsBefore = shellRenders.count;

        await panel.clickFile("Image9.jpg");
        await assertSelection(["Image9.jpg"]);
        await waitForCardRendersToSettle();

        expect([...cardRenders.byCard().keys()].sort()).toEqual(["Image5.jpg", "Image9.jpg"]);
        expect(cardRenders.count).toBeLessThanOrEqual(2 * STRICT_MODE_RENDERS);
        expect(shellRenders.count - shellsBefore).toBeLessThanOrEqual(2 * STRICT_MODE_RENDERS);
      });

      test("re-rendering the panel for an unrelated reason renders no card body", async () => {
        await renderGrid([1, 3]);
        const shellsBefore = shellRenders.count;

        await page.getByRole("button", { name: /views/i }).click();
        await expect.element(page.getByRole("menu")).toBeVisible();
        await waitForCardRendersToSettle();

        expect(cardRenders.count).toBe(0);
        expect(shellRenders.count - shellsBefore).toBe(0);
        await userEvent.keyboard("{Escape}");
      });

      test("a card shows its file's new name, whether the same file is renamed or replaced", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={4} controller={controller} />);
        await expect.element(panel.gridCell("Image1.jpg")).toBeVisible();

        controller.list[1].setName("Renamed.jpg");
        await expect.element(panel.gridCell("Renamed.jpg")).toBeVisible();

        controller.setList(controller.list.map((f, i) => (i === 2 ? mkStoryImage(2, { name: "Replaced.jpg" }) : f)));
        await expect.element(panel.gridCell("Replaced.jpg")).toBeVisible();
        expect(panel.gridCell("Image2.jpg").query()).toBeNull();
      });

      test("the tab stop, focus and Shift anchor stay on the same file when files are inserted before it", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={CARD_COUNT} controller={controller} />);
        await expect.element(panel.gridCell("Image3.jpg")).toBeVisible();
        await panel.clickFile("Image2.jpg");
        await pressKey("ArrowRight");
        await assertSelection(["Image3.jpg"]);
        await expect.poll(() => document.activeElement).toBe(card("Image3.jpg"));

        // Image3 moves from the end of the first row to the start of the second.
        controller.setList([mkStoryImage(100, { name: "Inserted.jpg" }), ...controller.list]);
        await expect.element(panel.gridCell("Inserted.jpg")).toBeVisible();

        await expect.poll(() => card("Image3.jpg").getAttribute("tabindex")).toBe("0");
        expect(filesGrid().querySelectorAll('[tabindex="0"]')).toHaveLength(1);
        await expect.poll(() => document.activeElement).toBe(card("Image3.jpg"));

        // Rows are now Inserted, Image0, Image1, Image2 / Image3, Image4, Image5, Image6.
        await panel.clickFile("Image5.jpg", { modifiers: ["Shift"] });
        await assertSelection(["Image3.jpg", "Image4.jpg", "Image5.jpg"]);
      });

      test("the tab stop and Shift anchor stay on the file first focused by keyboard when a file is inserted before it", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={CARD_COUNT} controller={controller} />);
        await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();
        card("Image0.jpg").focus();
        await assertSelection(["Image0.jpg"]);

        controller.setList([mkStoryImage(100, { name: "Inserted.jpg" }), ...controller.list]);
        await expect.element(panel.gridCell("Inserted.jpg")).toBeVisible();

        await expect.poll(() => card("Image0.jpg").getAttribute("tabindex")).toBe("0");
        expect(filesGrid().querySelectorAll('[tabindex="0"]')).toHaveLength(1);
        await expect.poll(() => document.activeElement).toBe(card("Image0.jpg"));
        await pressKey("Shift+ArrowRight");
        await assertSelection(["Image0.jpg", "Image1.jpg"]);
        expect(panel.gridCell("Inserted.jpg").element()).toHaveAttribute("aria-selected", "false");
      });

      test("when the tab-stop file leaves the listing, the tab stop moves to the file now in its place", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={CARD_COUNT} controller={controller} />);
        await expect.element(panel.gridCell("Image4.jpg")).toBeVisible();
        await panel.clickFile("Image4.jpg");
        await pressKey("ArrowRight");
        await expect.poll(() => document.activeElement).toBe(card("Image5.jpg"));

        controller.setList(controller.list.filter((f) => f.name !== "Image5.jpg"));
        await expect.element(panel.gridCell("Image5.jpg")).not.toBeInTheDocument();

        await expect.poll(() => card("Image6.jpg").getAttribute("tabindex")).toBe("0");
        expect(filesGrid().querySelectorAll('[tabindex="0"]')).toHaveLength(1);
        // Focus stays near the removed file; it never jumps back to the first card.
        expect([card("Image6.jpg"), document.body]).toContain(document.activeElement);
      });

      test("a tab stop that moves while focus is outside the grid leaves focus where it is", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={CARD_COUNT} controller={controller} />);
        await expect.element(panel.gridCell("Image4.jpg")).toBeVisible();
        await panel.clickFile("Image4.jpg");
        await pressKey("ArrowRight");
        await expect.poll(() => document.activeElement).toBe(card("Image5.jpg"));
        const views = page.getByRole("button", { name: /views/i }).element();
        if (!(views instanceof HTMLElement)) throw new Error("No Views button");
        views.focus();

        controller.setList(controller.list.filter((f) => f.name !== "Image5.jpg"));
        await expect.poll(() => card("Image6.jpg").getAttribute("tabindex")).toBe("0");
        await waitForCardRendersToSettle();

        expect(document.activeElement).toBe(views);
      });

      test("a card that is pressed and then moves to another row is not picked up", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={CARD_COUNT} controller={controller} />);
        await expect.element(panel.gridCell("Image3.jpg")).toBeVisible();
        const { left, top } = card("Image3.jpg").getBoundingClientRect();
        const at = { bubbles: true, button: 0, clientX: left + 10, clientY: top + 10 };
        card("Image3.jpg").dispatchEvent(new MouseEvent("mousedown", at));

        // Image3 moves from the end of the first row to the start of the second, so its card mounts again.
        controller.setList([mkStoryImage(100, { name: "Inserted.jpg" }), ...controller.list]);
        await expect.element(panel.gridCell("Inserted.jpg")).toBeVisible();
        // Longer than the card's hold delay plus dnd-kit's activation delay.
        await new Promise((resolve) => setTimeout(resolve, 1500));

        expect(dndLiveRegionText()).not.toMatch(/picked up/i);
        document.dispatchEvent(new MouseEvent("mouseup", at));
      });

      test("Shift-click after a listing refresh extends from the file clicked before it", async () => {
        const controller = {} as StoryListingController;
        render(<BunchOfImages count={8} controller={controller} />);
        await expect.element(panel.gridCell("Image1.jpg")).toBeVisible();
        await panel.clickFile("Image1.jpg");
        await assertSelection(["Image1.jpg"]);

        // A refresh replaces every file object, keeping ids and keys.
        controller.setList(controller.list.map((f) => mkStoryImage(f.id as number)));
        await waitForCardRendersToSettle();

        await panel.clickFile("Image6.jpg", { modifiers: ["Shift"] });
        await assertSelection(["Image1.jpg", "Image2.jpg", "Image5.jpg", "Image6.jpg"]);
      });

      test("only one card is a tab stop, and Space opens a focused folder", async () => {
        render(<NestedFoldersWithImageFile />);
        await expect.element(panel.gridCell("Outer folder")).toBeVisible();
        expect(filesGrid().querySelectorAll('[tabindex="0"]')).toHaveLength(1);

        card("Outer folder").focus();
        await userEvent.keyboard("[Space]");

        await expect.element(panel.gridCell("Inner folder")).toBeVisible();
        await expect.poll(() => panel.breadcrumbItems().elements().length).toBe(2);
      });
    });

    describe("Drag and drop", () => {
      beforeEach(() => {
        cardRenders.reset();
        interceptMoves();
      });

      test("moving a dragged file within one drop target does not re-render the other cards", async () => {
        await renderGrid(1);
        await startKeyboardDrag("Image0.jpg");
        await moveOverFolder1();
        await waitForCardRendersToSettle();
        const announcements = recordDropTargetAnnouncements();

        cardRenders.reset();
        const overlayBefore = dragOverlayTransform();
        const moves = 2;
        for (let i = 0; i < moves; i++) await userEvent.keyboard("{ArrowRight}");
        // The drag moved: the overlay follows it. No card body has to render for that.
        await expect.poll(dragOverlayTransform).not.toBe(overlayBefore);
        await waitForCardRendersToSettle();
        announcements.disconnect();

        // The folder stayed the drop target for every move.
        expect(announcements.overChanges()).toBe(0);
        expect(isOverFolder1()).toBe(true);
        // Nothing a card body shows changes while the target stays the same.
        expect([...cardRenders.byCard().keys()]).toEqual([]);

        // The drop lands on the folder the drag stayed over.
        await userEvent.keyboard("[Space]");
        await expect.poll(() => moveRequest.form?.get("target")).toBe("1");
        expect(moveRequest.form?.getAll("filesId[]")).toEqual(["0"]);
      });

      test("moving across drop targets re-renders at most the cards whose target state changed", async () => {
        await renderGrid(1);
        await startKeyboardDrag("Image0.jpg");
        const announcements = recordDropTargetAnnouncements();
        await waitForCardRendersToSettle();

        cardRenders.reset();
        for (let i = 0; i < 12; i++) await userEvent.keyboard("{ArrowRight}");
        await expect.poll(() => announcements.overChanges()).toBeGreaterThan(0);
        await waitForCardRendersToSettle();
        announcements.disconnect();

        /*
         * Each change of `over` changes what at most two cards show: the target
         * left and the target entered. The shells still re-render (they read
         * dnd-kit's context), the bodies do not.
         */
        expect([...cardRenders.byCard().keys()]).toEqual(["Folder1"]);
        expect(cardRenders.count).toBeLessThanOrEqual(announcements.overChanges() * 2 * STRICT_MODE_RENDERS);
        await userEvent.keyboard("{Escape}");
      });

      test("drag start re-renders only the dragged card and the drop-candidate folders", async () => {
        await renderGrid([1, 3]);

        await startKeyboardDrag("Image0.jpg");
        await waitForCardRendersToSettle();

        expect([...cardRenders.byCard().keys()].sort()).toEqual(["Folder1", "Folder3", "Image0.jpg"]);
        for (const renders of cardRenders.byCard().values())
          expect(renders).toBeLessThanOrEqual(2 * STRICT_MODE_RENDERS);
        await userEvent.keyboard("{Escape}");
      });

      test("a group pickup changes exactly the selected members and the remaining candidates", async () => {
        await renderGrid([1, 3]);
        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Image2.jpg", { modifiers: ["ControlOrMeta"] });
        await panel.clickFile("Folder3", { modifiers: ["ControlOrMeta"] });
        await expect.element(panel.selectionStatus).toHaveTextContent("2 files, 1 folder selected");
        await movePointerOffTheCards();
        await waitForCardRendersToSettle();
        cardRenders.reset();

        await startKeyboardDrag("Image0.jpg");
        await waitForCardRendersToSettle();

        // Folder3 is being moved, so it is no drop target: only Folder1 gains a hint.
        expect([...cardRenders.byCard().keys()].sort()).toEqual(["Folder1", "Folder3", "Image0.jpg", "Image2.jpg"]);
        expect(getComputedStyle(card("Folder1")).borderTopColor).not.toBe(
          getComputedStyle(card("Folder3")).borderTopColor,
        );

        await moveOverFolder1();
        await userEvent.keyboard("[Space]");
        await expect.poll(() => moveRequest.form?.get("target")).toBe("1");
        expect(moveRequest.form?.getAll("filesId[]").sort()).toEqual(["0", "2", "3"]);
      });

      test("a group cannot be dropped on one of its own folders", async () => {
        await renderGrid([1, 3]);
        await panel.clickFile("Image0.jpg");
        await panel.clickFile("Folder1", { modifiers: ["ControlOrMeta"] });
        await movePointerOffTheCards();
        await startKeyboardDrag("Image0.jpg");

        for (let i = 0; i < 12; i++) await userEvent.keyboard("{ArrowRight}");
        expect(dndLiveRegionText()).not.toMatch(/moved over droppable area 1\b/);
        await userEvent.keyboard("{Escape}");
        expect(moveRequest.form).toBeNull();
      });

      test("cancelling a drag moves nothing and restores every card", async () => {
        await renderGrid([1, 3]);
        await startKeyboardDrag("Image0.jpg");
        await moveOverFolder1();
        cardRenders.reset();

        await userEvent.keyboard("{Escape}");
        await expect.poll(dndLiveRegionText).toMatch(/cancelled/i);
        await waitForCardRendersToSettle();

        expect(moveRequest.form).toBeNull();
        expect([...cardRenders.byCard().keys()].sort()).toEqual(["Folder1", "Folder3", "Image0.jpg"]);
        expect(getComputedStyle(card("Folder1")).borderTopColor).toBe(
          getComputedStyle(card("Image5.jpg")).borderTopColor,
        );
      });

      /*
       * While a drag is held, candidate folders show a static border and only
       * the cancel button pulses. An infinite animation on every candidate
       * cost main-thread work on each frame. Only infinite CSS animations are
       * hints: the cards' entry Fade, ripples and MUI's hover and focus
       * transitions are finite and are ignored here.
       */
      describe("Drop-target hints", () => {
        const infiniteAnimations = (): Array<CSSAnimation> =>
          document
            .getAnimations()
            .filter(
              (a): a is CSSAnimation =>
                a instanceof CSSAnimation && a.effect?.getComputedTiming().iterations === Number.POSITIVE_INFINITY,
            );

        const cancelButton = () => page.getByRole("button", { name: "Cancel", exact: true });

        // A CSS colour as the browser serialises it in computed styles.
        function computedColour(colour: string): string {
          const probe = document.createElement("div");
          probe.style.color = colour;
          document.body.append(probe);
          const serialised = getComputedStyle(probe).color;
          probe.remove();
          return serialised;
        }

        const hintColour = () => computedColour(lighten(SELECTED_OR_FOCUS_BLUE, 0.6));

        function expectHintBorder(element: Element, pseudoElement?: string): void {
          const style = getComputedStyle(element, pseudoElement);
          expect(style.borderTopStyle).toBe("solid");
          expect(style.borderTopWidth).toBe("2px");
          expect(style.borderTopColor).toBe(hintColour());
        }

        const COMPOSITOR_ONLY_KEYS = ["composite", "computedOffset", "easing", "offset", "opacity"];

        // The cancel button's pulse is the only infinite animation, and it fades opacity alone.
        async function expectOnlyTheCancelButtonPulses(): Promise<void> {
          await expect.element(cancelButton()).toBeVisible();
          await expect.poll(() => infiniteAnimations().length).toBe(1);
          const effect = infiniteAnimations()[0].effect;
          if (!(effect instanceof KeyframeEffect)) throw new Error("Not a keyframe effect");
          expect(effect.target).toBe(cancelButton().element());
          expect(effect.pseudoElement).toBe("::after");
          const keyframes = effect.getKeyframes();
          for (const keyframe of keyframes) {
            expect(Object.keys(keyframe).filter((key) => !COMPOSITOR_ONLY_KEYS.includes(key))).toEqual([]);
          }
          expect(new Set(keyframes.map((keyframe) => keyframe.opacity)).size).toBeGreaterThan(1);
        }

        const folderCard = () => card("Folder1");

        test("in grid view, folder cards show a static hint and only the cancel button pulses", async () => {
          await renderGrid(1);
          expect(infiniteAnimations()).toEqual([]);

          await startKeyboardDrag("Image0.jpg");

          await expectOnlyTheCancelButtonPulses();
          expectHintBorder(folderCard());

          await moveOverFolder1();
          await expect
            .poll(() => getComputedStyle(folderCard()).borderTopColor)
            .toBe(computedColour(SELECTED_OR_FOCUS_BLUE));
          expect(computedColour(SELECTED_OR_FOCUS_BLUE)).not.toBe(hintColour());

          await userEvent.keyboard("{Escape}");
          await expect.poll(() => infiniteAnimations().length).toBe(0);
        });

        test("in tree view, folder tree items show a static hint and only the cancel button pulses", async () => {
          render(<BunchOfImages count={4} folderAt={1} />);
          await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();
          await panel.switchToTreeView();
          await expect.element(panel.treeItem("Image0.jpg")).toBeVisible();
          panel.treeItem("Image0.jpg").element().focus();
          await userEvent.keyboard("[Space]");
          await expect.poll(dndLiveRegionText).toMatch(/picked up/i);

          await expectOnlyTheCancelButtonPulses();
          const folderItem = panel.treeItem("Folder1").element();
          expectHintBorder(folderItem);

          for (let i = 0; i < 12 && !isOverFolder1(); i++) await userEvent.keyboard("{ArrowDown}");
          expect(isOverFolder1()).toBe(true);
          await expect
            .poll(() => getComputedStyle(folderItem).borderTopColor)
            .toBe(computedColour(SELECTED_OR_FOCUS_BLUE));

          await userEvent.keyboard("{Escape}");
          await expect.poll(() => infiniteAnimations().length).toBe(0);
        });

        // Media emulation goes through CDP, which only Chromium provides.
        test.skipIf(server.browser !== "chromium")(
          "with reduced motion, the cancel button shows a static hint and nothing pulses",
          async () => {
            await emulateReducedMotion();
            await renderGrid(1);

            await startKeyboardDrag("Image0.jpg");
            await expect.element(cancelButton()).toBeVisible();

            expectHintBorder(cancelButton().element(), "::after");
            expect(getComputedStyle(cancelButton().element(), "::after").opacity).toBe("1");
            expectHintBorder(folderCard());
            expect(infiniteAnimations()).toEqual([]);
            await userEvent.keyboard("{Escape}");
          },
        );
      });
    });
  });
});

// ── Render counting and drag helpers ─────────────────────────────────────────

const CARD_COUNT = 40;
const STRICT_MODE_RENDERS = 2;

const moveRequest: { form: FormData | null } = { form: null };

function interceptMoves(): void {
  moveRequest.form = null;
  worker.use(
    http.post("*/moveGalleriesElements", async ({ request }) => {
      moveRequest.form = await request.formData();
      return HttpResponse.json({ data: true, error: null, success: true, errorMsg: null });
    }),
  );
}

// The focusable card element around a named gridcell.
function card(name: string): HTMLElement {
  const element = panel.gridCell(name).element().parentElement;
  if (!(element instanceof HTMLElement)) throw new Error(`No card found for "${name}"`);
  return element;
}

// The listing's own grid; the info panel holds other grids.
const filesGrid = (): Element => page.getByRole("grid", { name: "grid view of files" }).element();

/*
 * A card under the pointer shows the theme's hover border, which hides the
 * drop-target styles. Clicking a card leaves the pointer there for later tests.
 */
async function movePointerOffTheCards(): Promise<void> {
  await userEvent.hover(page.getByRole("button", { name: /views/i }));
}

// dnd-kit announces drag start and each change of drop target here.
function dndLiveRegion(): Element {
  const liveRegion = document.querySelector('[id^="DndLiveRegion"]');
  if (!liveRegion) throw new Error("dnd-kit live region not found");
  return liveRegion;
}

const dndLiveRegionText = () => dndLiveRegion().textContent ?? "";

const isOverFolder1 = () => /moved over droppable area 1\b/.test(dndLiveRegionText());

// The positioned wrapper dnd-kit puts around the drag overlay's contents.
const dragOverlayTransform = (): string =>
  (document.querySelector(".MuiBadge-root")?.parentElement as HTMLElement | null)?.style.transform ?? "";

// Counts how often `over` changed, from what dnd-kit announces.
function recordDropTargetAnnouncements(): { overChanges: () => number; disconnect: () => void } {
  const liveRegion = dndLiveRegion();
  const announcements: Array<string> = [];
  const observer = new MutationObserver(() => {
    const text = liveRegion.textContent ?? "";
    if (/moved over droppable area|no longer over a droppable area/.test(text)) announcements.push(text);
  });
  observer.observe(liveRegion, { childList: true, characterData: true, subtree: true });
  return { overChanges: () => announcements.length, disconnect: () => observer.disconnect() };
}

// dnd-kit keeps measuring for a few commits after a drag starts.
async function waitForCardRendersToSettle(): Promise<void> {
  let previous = -1;
  await expect
    .poll(
      () => {
        const settled = cardRenders.count === previous;
        previous = cardRenders.count;
        return settled;
      },
      { interval: 200 },
    )
    .toBe(true);
}

async function renderGrid(folderAt?: number | ReadonlyArray<number>): Promise<void> {
  render(<BunchOfImages count={CARD_COUNT} folderAt={folderAt} />);
  await expect.element(panel.gridCell("Image0.jpg")).toBeVisible();
  await waitForCardRendersToSettle();
  /*
   * Guards the counting assumption: one Avatar per card and none
   * elsewhere. Total renders vary after mount, so count instances.
   */
  expect(cardRenders.byInstance.size).toBe(CARD_COUNT);
  expect([...cardRenders.byCard().keys()]).not.toContain("unknown");
  expect(cardRenders.byCard().size).toBe(CARD_COUNT);
  expect(shellRenders.count).toBeGreaterThanOrEqual(CARD_COUNT);
  await movePointerOffTheCards();
  cardRenders.reset();
}

async function startKeyboardDrag(name: string): Promise<void> {
  card(name).focus();
  await userEvent.keyboard("[Space]");
  await expect.poll(dndLiveRegionText).toMatch(/picked up/i);
}

async function moveOverFolder1(): Promise<void> {
  for (let i = 0; i < 12 && !isOverFolder1(); i++) await userEvent.keyboard("{ArrowRight}");
  expect(isOverFolder1()).toBe(true);
}

// ── Shared helpers ────────────────────────────────────────────────────────────

/**
 * Asserts that the given set of items is selected in the grid.
 *
 * Checks:
 * 1. Each named gridcell carries `aria-selected="true"`.
 * 2. The selection-status text in the listing-controls region accounts for
 *    exactly `expectedSelection.length` items total.
 */
async function assertSelection(expectedSelection: string[]): Promise<void> {
  for (const item of expectedSelection) {
    await expect.element(panel.gridCell(item)).toHaveAttribute("aria-selected", "true");
  }
  // Poll the status text because MobX state + React render is async.
  await expect
    .poll(() => {
      const statusEl = document.querySelector('[role="status"]');
      return statusEl?.textContent ?? "";
    })
    .toMatch(new RegExp(`(${expectedSelection.length} file|${expectedSelection.length} folder)`));
}

/**
 * Presses a keyboard key (with optional Shift modifier) via `userEvent.keyboard`.
 *
 * Translates Playwright's `"Shift+ArrowRight"` notation to the
 * `userEvent.keyboard` `{Shift>}{ArrowRight}{/Shift}` form.
 */
async function pressKey(key: "ArrowRight" | "Shift+ArrowRight" | "ArrowLeft" | "Shift+ArrowLeft"): Promise<void> {
  /*
   * Ensure the grid's roving-tabindex card holds focus before dispatching the
   * key, so the keydown bubbles up to the grid container's `onKeyDown` handler.
   * The component focuses this card itself (an effect keyed on the tab-stop
   * file), but that runs asynchronously: after a click + MobX/React
   * re-render the active element can momentarily fall back to `<body>`, which
   * would swallow the arrow key and leave the selection unchanged (the test
   * then polls until timeout). Re-focusing the card the grid renders with
   * `tabindex="0"` makes arrow-key navigation deterministic across engines.
   */
  await expect.poll(() => document.querySelector('[role="grid"] [tabindex="0"]') instanceof HTMLElement).toBe(true);
  const activeCard = document.querySelector('[role="grid"] [tabindex="0"]');
  if (activeCard instanceof HTMLElement) activeCard.focus();

  if (key.includes("+")) {
    const [modifier, base] = key.split("+");
    await userEvent.keyboard(`{${modifier}>}{${base}}{/${modifier}}`);
  } else {
    await userEvent.keyboard(`{${key}}`);
  }
}
