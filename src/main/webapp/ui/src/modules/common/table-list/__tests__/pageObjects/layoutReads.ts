import type { Locator } from "vitest/browser";

export type Point = { x: number; y: number };

export function center(element: Element): Point {
  const rect = element.getBoundingClientRect();
  return { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 };
}

export async function nextFrame(): Promise<void> {
  await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
}

export function itemFor(handle: Locator): HTMLElement {
  const item = handle.element().closest<HTMLElement>('li, [data-slot="badge"]');
  if (!item) throw new Error(`No sortable item contains ${handle.toString()}`);
  return item;
}

export function itemTop(handle: Locator): number {
  return itemFor(handle).getBoundingClientRect().top;
}

export function itemLeft(handle: Locator): number {
  return itemFor(handle).getBoundingClientRect().left;
}

export function itemWidth(handle: Locator): number {
  return itemFor(handle).getBoundingClientRect().width;
}

export function columnDragOverlayText(): string {
  return document.querySelector<HTMLElement>('[data-slot="badge"][aria-hidden="true"]')?.textContent?.trim() ?? "";
}

export function filterScrollTop(list: Locator): number {
  return list.element().scrollTop;
}

export function filterPreviewOffset(handle: Locator): number {
  return new DOMMatrixReadOnly(itemFor(handle).style.transform).m42;
}

export function filterDraftOrder(list: Locator): string {
  return Array.from(list.element().querySelectorAll<HTMLInputElement>('input[type="text"]'))
    .map((input) => input.value)
    .join(",");
}

export function columnWidth(resizeHandle: Locator): number {
  const header = resizeHandle.element().closest("th");
  if (!header) throw new Error(`No column header contains ${resizeHandle.toString()}`);
  return header.getBoundingClientRect().width;
}

export function resizeIndicatorTransform(resizeHandle: Locator): string {
  const indicator = resizeHandle.element().querySelector<HTMLElement>('span[aria-hidden="true"]');
  if (!indicator) throw new Error(`No resize indicator found in ${resizeHandle.toString()}`);
  return indicator.style.transform;
}
