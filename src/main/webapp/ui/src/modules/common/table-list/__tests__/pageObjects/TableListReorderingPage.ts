import { type Locator, page, userEvent } from "vitest/browser";
import { center, nextFrame, type Point } from "./layoutReads";
import { touchEvent } from "./touchEvents";

export class TableListReorderingPage {
  private mousePosition: Point | null = null;
  private resizePosition: Point | null = null;
  private touchPosition: Point | null = null;
  private touchTarget: EventTarget | null = null;

  get filterButton(): Locator {
    return page.getByRole("button", { name: "Filters 12 rules applied" });
  }

  get sortingButton(): Locator {
    return page.getByRole("button", { name: "Sort 3 rules active" });
  }

  get columnsButton(): Locator {
    return page.getByRole("button", { name: /^Columns/ });
  }

  get filterList(): Locator {
    return page.getByRole("list", { name: "Filter records" });
  }

  get sortingList(): Locator {
    return page.getByRole("list", { name: "Sort priority" });
  }

  get shownColumns(): Locator {
    return page.getByRole("group", { name: "Shown" });
  }

  get hiddenColumns(): Locator {
    return page.getByRole("group", { name: "Hidden" });
  }

  get filterState(): Locator {
    return page.getByLabelText("Filter state");
  }

  get sortingState(): Locator {
    return page.getByLabelText("Sorting state");
  }

  get columnState(): Locator {
    return page.getByLabelText("Column state");
  }

  get searchParameters(): Locator {
    return page.getByLabelText("Search parameters");
  }

  get commitCounts(): Locator {
    return page.getByLabelText("Commit counts");
  }

  filterHandle(number: number): Locator {
    return page.getByRole("button", { name: `Drag filter ${number}`, exact: true });
  }

  sortingHandle(number: number): Locator {
    return page.getByRole("button", { name: `Drag sort rule ${number}` });
  }

  sortingItem(number: number): Locator {
    return this.sortingList.getByRole("listitem").filter({ has: this.sortingHandle(number) });
  }

  columnHandle(label: string): Locator {
    return page.getByRole("button", { name: `Drag ${label} column` });
  }

  shownColumnHandle(label: string): Locator {
    return this.shownColumns.getByRole("button", { name: `Drag ${label} column` });
  }

  hiddenColumnHandle(label: string): Locator {
    return this.hiddenColumns.getByRole("button", { name: `Drag ${label} column` });
  }

  sortingDirection(label: string): Locator {
    return page.getByRole("combobox", { name: `Direction for ${label}` });
  }

  removeSort(label: string): Locator {
    return page.getByRole("button", { name: `Remove ${label} from sorting` });
  }

  resizeHandle(label: string): Locator {
    return page.getByRole("button", { name: `Resize column ${label}` });
  }

  async openFilters(): Promise<void> {
    await userEvent.click(this.filterButton);
    await this.filterList.findElement();
    // Synthetic drags read coordinates directly, so wait for the popup's entrance animation.
    const popup = this.filterList.element().closest<HTMLElement>('[data-slot="popover-content"]');
    await Promise.all(popup?.getAnimations({ subtree: true }).map((animation) => animation.finished) ?? []);
  }

  async openSorting(): Promise<void> {
    await userEvent.click(this.sortingButton);
    await this.sortingList.findElement();
  }

  async openColumns(): Promise<void> {
    await userEvent.click(this.columnsButton);
    await this.shownColumns.findElement();
  }

  async resetCommitCounts(): Promise<void> {
    await userEvent.click(page.getByRole("button", { name: "Reset change counters" }));
  }

  async applyFilters(): Promise<void> {
    await userEvent.click(page.getByRole("button", { name: "Apply filters" }));
  }

  async selectSortingDirection(label: string, direction: "asc" | "desc"): Promise<void> {
    await userEvent.selectOptions(this.sortingDirection(label), direction);
  }

  async removeSorting(label: string): Promise<void> {
    await userEvent.click(this.removeSort(label));
  }

  async startMouseColumnResize(label: string): Promise<void> {
    // Hovering scrolls the handle and the test iframe into view, since the pointer only presses what is on screen.
    await userEvent.hover(this.resizeHandle(label));
    const start = center(this.resizeHandle(label).element());
    await userEvent.pointer({ coords: { x: start.x, y: start.y }, keys: "[MouseLeft>]" });
    this.resizePosition = start;
    await nextFrame();
  }

  async moveMouseColumnResize(delta: number): Promise<void> {
    if (!this.resizePosition) throw new Error("No column resize is active");
    this.resizePosition = { x: this.resizePosition.x + delta, y: this.resizePosition.y };
    await userEvent.pointer({ coords: { x: this.resizePosition.x, y: this.resizePosition.y } });
    await nextFrame();
  }

  async finishMouseColumnResize(): Promise<void> {
    if (!this.resizePosition) throw new Error("No column resize is active");
    await userEvent.pointer({ keys: "[/MouseLeft]" });
    this.resizePosition = null;
    await nextFrame();
  }

  async resizeColumnWithTouch(label: string, delta: number): Promise<void> {
    const handle = this.resizeHandle(label).element();
    const start = center(handle);
    const end = { x: start.x + delta, y: start.y };
    handle.dispatchEvent(touchEvent("touchstart", handle, start));
    handle.dispatchEvent(touchEvent("touchmove", handle, end));
    await nextFrame();
    handle.dispatchEvent(touchEvent("touchend", handle, end));
    await nextFrame();
  }

  async resizeColumnWithKeyboard(label: string, keys: string): Promise<void> {
    this.resizeHandle(label).element().focus();
    await userEvent.keyboard(keys);
    await nextFrame();
  }

  async startMouseDrag(handle: Locator): Promise<void> {
    const start = center(handle.element());
    await userEvent.pointer({ coords: { x: start.x, y: start.y }, keys: "[MouseLeft>]" });
    this.mousePosition = { x: start.x, y: start.y + 8 };
    await userEvent.pointer({ coords: { x: this.mousePosition.x, y: this.mousePosition.y } });
    await nextFrame();
  }

  async moveMouseTo(target: Locator): Promise<void> {
    this.mousePosition = center(target.element());
    await userEvent.pointer({ coords: { x: this.mousePosition.x, y: this.mousePosition.y } });
    await nextFrame();
  }

  async moveMouseToColumnDropZoneEdge(section: "shown" | "hidden"): Promise<void> {
    if (!this.mousePosition) throw new Error("No mouse drag is active");
    const rect = (section === "shown" ? this.shownColumns : this.hiddenColumns).element().getBoundingClientRect();
    this.mousePosition = {
      x: this.mousePosition.x,
      y: section === "shown" ? rect.bottom - 5 : rect.top + 5,
    };
    await userEvent.pointer({ coords: { x: this.mousePosition.x, y: this.mousePosition.y } });
    await nextFrame();
  }

  async moveMouseNearFilterBottom(): Promise<void> {
    const rect = this.filterList.element().getBoundingClientRect();
    this.mousePosition = { x: rect.left + rect.width / 2, y: rect.bottom - 8 };
    await userEvent.pointer({ coords: { x: this.mousePosition.x, y: this.mousePosition.y } });
    await nextFrame();
    this.mousePosition = { x: rect.left + rect.width / 2, y: rect.bottom - 2 };
    await userEvent.pointer({ coords: { x: this.mousePosition.x, y: this.mousePosition.y } });
    await nextFrame();
  }

  async finishMouseDrag(): Promise<void> {
    if (!this.mousePosition) throw new Error("No mouse drag is active");
    await userEvent.pointer({ keys: "[/MouseLeft]" });
    this.mousePosition = null;
    await nextFrame();
    await nextFrame();
    await nextFrame();
    await nextFrame();
  }

  async cancelMouseDrag(): Promise<void> {
    await userEvent.keyboard("{Escape}");
    // Release the pressed button too, so the next drag starts from a clean pointer.
    await userEvent.pointer({ keys: "[/MouseLeft]" });
    this.mousePosition = null;
    await nextFrame();
  }

  async keyboardMove(
    handle: Locator,
    arrow: "{ArrowDown}" | "{ArrowUp}",
    finish: "{Space}" | "{Escape}" = "{Space}",
  ): Promise<void> {
    handle.element().focus();
    await userEvent.keyboard("{Space}");
    await nextFrame();
    await userEvent.keyboard(arrow);
    await nextFrame();
    await userEvent.keyboard(finish);
  }

  startTouchDrag(handle: Locator): void {
    const element = handle.element();
    this.touchTarget = element;
    this.touchPosition = center(element);
    element.dispatchEvent(touchEvent("touchstart", element, this.touchPosition));
  }

  async moveTouchTo(target: Locator): Promise<void> {
    if (!this.touchTarget) throw new Error("No touch drag is active");
    this.touchPosition = center(target.element());
    this.touchTarget.dispatchEvent(touchEvent("touchmove", this.touchTarget, this.touchPosition));
    await nextFrame();
  }

  async finishTouchDrag(): Promise<void> {
    if (!this.touchTarget || !this.touchPosition) throw new Error("No touch drag is active");
    this.touchTarget.dispatchEvent(touchEvent("touchend", this.touchTarget, this.touchPosition));
    this.touchTarget = null;
    this.touchPosition = null;
    await nextFrame();
  }

  /** A touch that moves onto `target` straight away, well before the sensor's 200 ms delay: a scroll, not a drag. */
  async swipeDragHandle(handle: Locator, target: Locator): Promise<void> {
    const element = handle.element();
    const end = center(target.element());
    element.dispatchEvent(touchEvent("touchstart", element, center(element)));
    element.dispatchEvent(touchEvent("touchmove", element, end));
    element.dispatchEvent(touchEvent("touchend", element, end));
    await new Promise((resolve) => setTimeout(resolve, 300));
    await nextFrame();
  }
}
