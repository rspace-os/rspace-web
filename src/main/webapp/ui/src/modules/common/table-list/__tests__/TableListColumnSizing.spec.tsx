import "@/modules/common/styles/index.css";
import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { commands, page } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { renderStory } from "./fixtures/tableListReordering";
import { columnWidth, resizeIndicatorTransform } from "./pageObjects/layoutReads";
import { TableListReorderingPage } from "./pageObjects/TableListReorderingPage";
import { reorderingStorageKey, TableListReorderingStory } from "./TableListReordering.story";

declare module "vitest/browser" {
  interface BrowserCommands {
    resizeTableColumn(label: string, delta: number): Promise<boolean>;
  }
}

afterEach(() => {
  cleanup();
});

describe("TableList column resizing", () => {
  beforeEach(async () => {
    await page.viewport(1280, 800);
  });
  test("keeps sticky Actions at the container edge when the fill column reaches its maximum", async () => {
    render(<TableListReorderingStory intrinsicWidths maxWidth={240} />);
    const table = new TableListReorderingPage();
    await table.resizeColumnWithKeyboard("Owner", "{ArrowRight}");
    await expectNoAxeViolations();
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(240, 0);
    const actions = page.getByRole("columnheader", { name: "Actions", exact: true });
    expect(getComputedStyle(actions.element()).position).toBe("sticky");
    await expect
      .poll(() => {
        const container = page.getByRole("table").element().parentElement;
        if (!container) throw new Error("Table container unavailable");
        return actions.element().getBoundingClientRect().right - container.getBoundingClientRect().right;
      })
      .toBeCloseTo(0, 0);
  });

  test("refits the fill after clicking its handle without movement", async () => {
    render(<TableListReorderingStory intrinsicWidths />);
    const table = new TableListReorderingPage();
    await table.resizeHandle("Title").click();
    const before = columnWidth(table.resizeHandle("Title"));
    await page.viewport(800, 800);
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeLessThan(before);
  });

  test("cancels capture when a rendered header is missing", async () => {
    render(<TableListReorderingStory intrinsicWidths />);
    const table = new TableListReorderingPage();
    const owner = page.getByRole("columnheader", { name: "Owner", exact: true }).element();
    const id = owner.getAttribute("data-column-id");
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    try {
      owner.removeAttribute("data-column-id");
      const before = columnWidth(table.resizeHandle("Title"));
      await table.resizeColumnWithKeyboard("Title", "{ArrowRight}");
      expect(warn).toHaveBeenCalledWith("Missing rendered header for column owner; cancelling column resize");
      expect(columnWidth(table.resizeHandle("Title"))).toBe(before);
      expect(page.getByRole("table").element()).toHaveClass("table-auto");
    } finally {
      if (id) owner.setAttribute("data-column-id", id);
      warn.mockRestore();
    }
    await table.resizeColumnWithKeyboard("Title", "{ArrowRight}");
    expect(page.getByRole("table").element()).toHaveClass("table-fixed");
  });

  test("keeps a user-shrunk fill width and starts the next resize there", async () => {
    render(<TableListReorderingStory intrinsicWidths />);
    const table = new TableListReorderingPage();
    const initial = columnWidth(table.resizeHandle("Title"));
    await table.resizeColumnWithKeyboard("Title", "{ArrowLeft}");
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(initial - 16, 0);
    await table.resizeColumnWithKeyboard("Title", "{ArrowLeft}".repeat(20));
    const element = page.getByRole("table").element();
    expect(element.getBoundingClientRect().width).toBe(element.parentElement?.clientWidth);
    const before = columnWidth(table.resizeHandle("Title"));
    await table.resizeColumnWithKeyboard("Title", "{ArrowRight}");
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(before + 16, 0);
  });

  test("refits an untouched fill when the Columns panel hides a column after capture", async () => {
    render(<TableListReorderingStory intrinsicWidths />);
    const table = new TableListReorderingPage();
    await table.resizeColumnWithKeyboard("Owner", "{ArrowLeft}");
    const before = columnWidth(table.resizeHandle("Title"));
    await table.openColumns();
    await page.getByRole("button", { name: "Hide Score column", exact: true }).click();
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeGreaterThan(before);
    const element = page.getByRole("table").element();
    expect(element.getBoundingClientRect().width).toBeCloseTo(element.parentElement?.clientWidth ?? 0, 0);
  });

  test("refits an untouched fill on container shrink but preserves a user-sized fill", async () => {
    render(<TableListReorderingStory intrinsicWidths contentWidths />);
    const table = new TableListReorderingPage();
    await table.resizeColumnWithKeyboard("Owner", "{ArrowRight}");
    const before = columnWidth(table.resizeHandle("Title"));
    await page.viewport(800, 800);
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeLessThan(before);
    await table.resizeColumnWithKeyboard("Title", "{ArrowRight}");
    const chosen = columnWidth(table.resizeHandle("Title"));
    await page.viewport(700, 800);
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(chosen, 0);
  });

  test.each(["keyboard", "touch"] as const)("captures fitted widths on a fresh %s resize", async (input) => {
    render(<TableListReorderingStory intrinsicWidths />);
    const table = new TableListReorderingPage();
    const before = columnWidth(table.resizeHandle("Title"));
    if (input === "keyboard") await table.resizeColumnWithKeyboard("Title", "{ArrowRight}");
    else await table.resizeColumnWithTouch("Title", 16);
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(before + 16, 0);
  });

  test("native pointer resize focuses the handle and preserves widths after hiding the fill column", async () => {
    render(<TableListReorderingStory intrinsicWidths />);
    const table = new TableListReorderingPage();
    const before = columnWidth(table.resizeHandle("Title"));
    expect(await commands.resizeTableColumn("Title", 64)).toBe(true);
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(before + 64, 0);
    await table.openColumns();
    await page.getByRole("button", { name: "Hide Title column", exact: true }).click();
    await page.getByRole("button", { name: /^Columns/ }).click();
    const actions = page.getByRole("columnheader", { name: "Actions", exact: true });
    const tableElement = page.getByRole("table").element();
    expect(actions.element().getBoundingClientRect().right).toBeCloseTo(
      tableElement.parentElement?.getBoundingClientRect().right ?? 0,
      0,
    );
    expect(page.getByRole("columnheader").all()).toHaveLength(3);

    const ownerBefore = columnWidth(table.resizeHandle("Owner"));
    await commands.resizeTableColumn("Owner", 32);
    await expect.poll(() => columnWidth(table.resizeHandle("Owner"))).toBeCloseTo(ownerBefore + 32, 0);
    await table.resizeColumnWithKeyboard("Owner", "{ArrowLeft}{ArrowLeft}{ArrowLeft}");
    const element = page.getByRole("table").element();
    expect(element.getBoundingClientRect().width).toBeGreaterThanOrEqual(element.parentElement?.clientWidth ?? 0);
    await table.resizeColumnWithKeyboard("Owner", "{Enter}");
    expect(element).toHaveClass("table-auto");
    const resetWidth = columnWidth(table.resizeHandle("Owner"));
    await table.resizeColumnWithKeyboard("Owner", "{ArrowRight}");
    await expect.poll(() => columnWidth(table.resizeHandle("Owner"))).toBeCloseTo(resetWidth + 16, 0);
  });

  test("honours rendered widths when resizing fill and content columns", async () => {
    render(<TableListReorderingStory intrinsicWidths contentWidths />);
    const table = new TableListReorderingPage();
    const titleBefore = columnWidth(table.resizeHandle("Title"));
    await table.startMouseColumnResize("Title");
    await table.moveMouseColumnResize(64);
    await table.finishMouseColumnResize();
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(titleBefore + 64, 0);

    await table.resizeColumnWithKeyboard("Title", "{ArrowRight}{ArrowRight}{ArrowLeft}");
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(titleBefore + 80, 0);
    await table.resizeColumnWithTouch("Owner", -300);
    await expect.poll(() => columnWidth(table.resizeHandle("Owner"))).toBeCloseTo(120, 0);
    const actionsBefore = columnWidth(table.resizeHandle("Actions"));
    await table.resizeColumnWithKeyboard("Actions", "{ArrowRight}");
    await expect.poll(() => columnWidth(table.resizeHandle("Actions"))).toBeCloseTo(actionsBefore + 16, 0);
    const element = page.getByRole("table").element();
    expect(element.getBoundingClientRect().width).toBeGreaterThanOrEqual(element.parentElement?.clientWidth ?? 0);
    await table.resizeColumnWithKeyboard("Title", "{Enter}");
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(titleBefore, 0);
    await table.resizeColumnWithKeyboard("Title", "{ArrowRight}{ }");
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(titleBefore, 0);
    await table.resizeColumnWithKeyboard("Title", "{ArrowRight}");
    await table.resizeHandle("Title").dblClick();
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeCloseTo(titleBefore, 0);
  });

  test("resizes field and React columns without persisting their widths", async () => {
    const table = await renderStory(true);
    const searchBefore = table.searchParameters.element().textContent ?? "";
    const storageBefore = localStorage.getItem(reorderingStorageKey);

    const titleBefore = columnWidth(table.resizeHandle("Title"));
    await table.startMouseColumnResize("Title");
    await table.moveMouseColumnResize(64);
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBe(titleBefore);
    await expect.poll(() => resizeIndicatorTransform(table.resizeHandle("Title"))).toBe("translateX(64px)");
    await table.finishMouseColumnResize();
    await expect.poll(() => columnWidth(table.resizeHandle("Title"))).toBeGreaterThan(titleBefore + 48);
    await expect.poll(() => resizeIndicatorTransform(table.resizeHandle("Title"))).toBe("translateX(0px)");

    await table.resizeColumnWithTouch("Owner", -300);
    await expect.poll(() => columnWidth(table.resizeHandle("Owner"))).toBeGreaterThanOrEqual(119);
    await expect.poll(() => columnWidth(table.resizeHandle("Owner"))).toBeLessThan(121);

    await table.resizeColumnWithKeyboard("Actions", "{ArrowLeft}{ArrowLeft}{ArrowLeft}");
    await expect.poll(() => columnWidth(table.resizeHandle("Actions"))).toBeGreaterThanOrEqual(95);
    await expect.poll(() => columnWidth(table.resizeHandle("Actions"))).toBeLessThan(97);

    await table.resizeColumnWithKeyboard("Actions", "{Enter}");
    await expect.poll(() => columnWidth(table.resizeHandle("Actions"))).toBeGreaterThanOrEqual(119);

    expect(table.searchParameters.element().textContent ?? "").toBe(searchBefore);
    expect(localStorage.getItem(reorderingStorageKey)).toBe(storageBefore);
  });
});
