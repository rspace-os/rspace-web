import "@/modules/common/styles/index.css";
import { cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";
import { renderStory } from "./fixtures/tableListReordering";
import { columnWidth, resizeIndicatorTransform } from "./pageObjects/layoutReads";
import { reorderingStorageKey } from "./TableListReordering.story";

afterEach(() => {
  cleanup();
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
