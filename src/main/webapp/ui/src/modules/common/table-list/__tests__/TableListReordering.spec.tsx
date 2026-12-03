import "@/modules/common/styles/index.css";
import { cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";
import {
  columnDragOverlayText,
  columnWidth,
  filterDraftOrder,
  filterPreviewOffset,
  filterScrollTop,
  itemLeft,
  itemTop,
  itemWidth,
  resizeIndicatorTransform,
} from "./pageObjects/layoutReads";
import { TableListReorderingPage } from "./pageObjects/TableListReorderingPage";
import { reorderingStorageKey, reorderingWhere, TableListReorderingStory } from "./TableListReordering.story";

const reorderedFilters = [...Array.from({ length: 11 }, (_, index) => `rule-${index + 2}`), "rule-1"].join(",");
const initialFilters = Array.from({ length: 12 }, (_, index) => `rule-${index + 1}`).join(",");

function storedView(): { columns: string | null; sort: string | null; where: string | null } | null {
  const value = localStorage.getItem(reorderingStorageKey);
  return value ? JSON.parse(value) : null;
}

async function renderStory(persist = false): Promise<TableListReorderingPage> {
  if (persist) localStorage.removeItem(reorderingStorageKey);
  const search = `?${new URLSearchParams({ "reordering-browser.where": reorderingWhere })}`;
  render(<TableListReorderingStory persist={persist} search={search} />);
  const table = new TableListReorderingPage();
  await expect.element(table.filterState).toHaveTextContent(initialFilters);
  if (persist) await expect.poll(() => storedView()?.where).toBe(reorderingWhere);
  await table.resetCommitCounts();
  await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
  return table;
}

afterEach(() => {
  cleanup();
});

describe("TableList drag and drop", () => {
  test("previews and commits a pointer column reorder once", async () => {
    const table = await renderStory(true);
    await table.openColumns();

    const title = table.columnHandle("Title");
    const score = table.columnHandle("Score");
    const titleWidthBefore = itemWidth(title);
    const scoreBefore = itemLeft(score);
    await table.startMouseDrag(title);
    await table.moveMouseTo(score);

    await expect.poll(() => itemLeft(score)).toBeLessThan(scoreBefore);
    await expect.poll(() => itemWidth(title)).toBe(titleWidthBefore);
    await expect.element(table.columnState).toHaveTextContent("title,owner,score");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");

    await table.finishMouseDrag();

    await expect.element(table.columnState).toHaveTextContent("owner,score,title");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,1");
    await expect
      .poll(() => JSON.parse(storedView()?.columns ?? "null"))
      .toEqual({ fields: ["owner", "score", "title"] });
  });

  test("moves columns between shown and hidden sections without preview commits", async () => {
    const table = await renderStory();
    await table.openColumns();

    await table.startMouseDrag(table.columnHandle("Title"));
    await table.moveMouseTo(table.columnHandle("Enabled"));
    await expect.element(table.hiddenColumnHandle("Title")).toBeInTheDocument();
    await expect.element(table.columnState).toHaveTextContent("title,owner,score");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
    await table.finishMouseDrag();

    await expect.element(table.columnState).toHaveTextContent("owner,score");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,1");

    await table.startMouseDrag(table.columnHandle("Enabled"));
    await table.moveMouseTo(table.columnHandle("Owner"));
    await expect.element(table.shownColumnHandle("Enabled")).toBeInTheDocument();
    await expect.element(table.commitCounts).toHaveTextContent("0,0,1");
    await table.finishMouseDrag();

    await expect.element(table.columnState).toMatchTextContent("enabled");
    await expect.element(table.columnState).not.toMatchTextContent("title");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,2");

    await table.resetCommitCounts();
    const stateBeforeHiddenReorder = table.columnState.element().textContent ?? "";
    await table.startMouseDrag(table.hiddenColumnHandle("Modified"));
    await table.moveMouseTo(table.hiddenColumnHandle("Title"));
    await table.finishMouseDrag();

    await expect.element(table.columnState).toHaveTextContent(stateBeforeHiddenReorder);
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
  });

  test("moves a column back across sections during the same pointer drag", async () => {
    const table = await renderStory();
    await table.openColumns();

    await table.startMouseDrag(table.hiddenColumnHandle("Enabled"));
    await expect.poll(() => columnDragOverlayText()).toBe("Enabled");
    await table.moveMouseToColumnDropZoneEdge("shown");
    await expect.element(table.shownColumnHandle("Enabled")).toBeInTheDocument();

    await table.moveMouseToColumnDropZoneEdge("hidden");
    await expect.element(table.hiddenColumnHandle("Enabled")).toBeInTheDocument();
    await table.finishMouseDrag();

    await expect.element(table.columnState).toHaveTextContent("title,owner,score");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
  });

  test("supports keyboard drop, keyboard cancel, direction changes, and removal", async () => {
    const table = await renderStory();
    await table.openSorting();

    await table.keyboardMove(table.sortingHandle(1), "{ArrowDown}");

    await expect.element(table.sortingState).toHaveTextContent("owner:asc,title:asc,score:desc");
    await expect.element(table.commitCounts).toHaveTextContent("0,1,0");
    await expect
      .poll(() => document.querySelector('[id^="DndLiveRegion"]')?.textContent)
      .toBe("Title was dropped over Owner.");

    await table.resetCommitCounts();
    const beforeCancel = table.sortingState.element().textContent ?? "";
    await table.keyboardMove(table.sortingHandle(1), "{ArrowDown}", "{Escape}");

    await expect.element(table.sortingState).toHaveTextContent(beforeCancel);
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");

    await table.selectSortingDirection("Owner", "desc");
    await table.removeSorting("Score");

    await expect.element(table.sortingState).toHaveTextContent("owner:desc,title:asc");
    await expect.element(table.commitCounts).toHaveTextContent("0,2,0");
  });

  test("supports delayed touch dragging", async () => {
    const table = await renderStory();
    await table.openSorting();

    const first = table.sortingHandle(1);
    const third = table.sortingHandle(3);
    const thirdBefore = itemTop(third);
    table.startTouchDrag(first);
    await expect.element(table.sortingItem(1)).toHaveClass("opacity-60");
    await table.moveTouchTo(table.sortingHandle(2));
    await table.moveTouchTo(third);

    await expect.poll(() => itemTop(third)).toBeLessThan(thirdBefore);

    await expect.element(table.sortingState).toHaveTextContent("title:asc,owner:asc,score:desc");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
    await table.finishTouchDrag();

    await expect.element(table.sortingState).toHaveTextContent("owner:asc,score:desc,title:asc");
    await expect.element(table.commitCounts).toHaveTextContent("0,1,0");
  });

  test("leaves sorting unchanged when a touch moves over another rule before the drag delay", async () => {
    const table = await renderStory();
    await table.openSorting();

    const stateBefore = table.sortingState.element().textContent ?? "";
    await table.swipeDragHandle(table.sortingHandle(1), table.sortingHandle(3));

    await expect.element(table.sortingState).toHaveTextContent(stateBefore);
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
  });

  test("moves a hidden column into Shown from the keyboard and announces it by name", async () => {
    const table = await renderStory();
    await table.openColumns();

    await table.keyboardMove(table.hiddenColumnHandle("Enabled"), "{ArrowUp}");

    await expect.element(table.shownColumnHandle("Enabled")).toBeInTheDocument();
    await expect.element(table.columnState).toMatchTextContent("enabled");
    await expect.element(table.commitCounts).toHaveTextContent("0,0,1");
    await expect
      .poll(() => document.querySelector('[id^="DndLiveRegion"]')?.textContent)
      .toMatch(/^Enabled was dropped over [A-Z][a-z]+\.$/);
  });

  test("auto-scrolls filters during a pointer drag and persists only after Apply", async () => {
    const table = await renderStory();
    await table.openFilters();

    await table.startMouseDrag(table.filterHandle(1));
    await table.moveMouseNearFilterBottom();

    await expect.poll(() => filterScrollTop(table.filterList), { timeout: 3000 }).toBeGreaterThan(0);
    await expect.element(table.filterState).toHaveTextContent(initialFilters);
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");

    // Keep the pointer at the edge until auto-scroll previews a drop after the final row.
    await expect.poll(() => filterPreviewOffset(table.filterHandle(12)), { timeout: 12000 }).toBeLessThan(0);
    await table.finishMouseDrag();

    await expect.poll(() => filterDraftOrder(table.filterList)).toBe(reorderedFilters);

    await expect.element(table.filterState).toHaveTextContent(initialFilters);
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
    await table.applyFilters();

    await expect.element(table.filterState).toHaveTextContent(reorderedFilters);
    await expect.element(table.commitCounts).toHaveTextContent("1,0,0");
  });

  test("cancels a pointer drag without changing or persisting the layout", async () => {
    const table = await renderStory(true);
    await table.openColumns();

    const stateBefore = table.columnState.element().textContent ?? "";
    const storageBefore = localStorage.getItem(reorderingStorageKey);
    await table.startMouseDrag(table.columnHandle("Title"));
    await table.moveMouseTo(table.columnHandle("Score"));
    await table.cancelMouseDrag();

    await expect.element(table.columnState).toHaveTextContent(stateBefore);
    await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
    expect(localStorage.getItem(reorderingStorageKey)).toBe(storageBefore);
  });
});

describe("TableList column resizing", () => {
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
