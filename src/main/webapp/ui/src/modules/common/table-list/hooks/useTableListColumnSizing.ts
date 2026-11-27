import type {
  ColumnDef,
  ColumnOrderState,
  ColumnSizingState,
  ColumnVisibilityState,
  Table,
  Updater,
} from "@tanstack/react-table";
import { functionalUpdate } from "@tanstack/react-table";
import { clamp } from "es-toolkit";
import { useCallback, useRef, useState } from "react";
import { flushSync } from "react-dom";
import type { tableListFeatures } from "../utils/features";

/** React-owned column sizes: the sizes captured at the first resize, the user's edits and the fill column's refit. */
export function useTableListColumnSizing<TDocument extends Record<string, unknown>>({
  columns,
  columnOrder,
  columnVisibility,
}: {
  columns: readonly ColumnDef<typeof tableListFeatures, TDocument, unknown>[];
  columnOrder: ColumnOrderState;
  columnVisibility: ColumnVisibilityState;
}) {
  // React owns the column sizes: the sizes captured at the first resize plus the user's edits.
  const [storedSizing, setStoredSizing] = useState<ColumnSizingState>({});
  const [capturedLayout, setCapturedLayout] = useState(false);
  const [userSizedFillId, setUserSizedFillId] = useState<string | null>(null);
  // A fill resize that starts the capture works from the measured fill width until it ends.
  const [capturingFillId, setCapturingFillId] = useState<string | null>(null);
  // Written and read only in resize handlers.
  const pendingFillResize = useRef<{ id: string; size: number } | null>(null);
  const [containerWidth, setContainerWidth] = useState(0);
  const observeContainer = useCallback((container: HTMLDivElement) => {
    const observer = new ResizeObserver(() => setContainerWidth(container.clientWidth));
    observer.observe(container);
    setContainerWidth(container.clientWidth);
    return () => observer.disconnect();
  }, []);
  const [overflowing, setOverflowing] = useState(false);
  const observeTable = useCallback((element: HTMLTableElement) => {
    const scroller = element.parentElement;
    if (!scroller) return;
    const updateOverflow = () => setOverflowing(scroller.scrollWidth > scroller.clientWidth);
    const observer = new ResizeObserver(updateOverflow);
    observer.observe(element);
    observer.observe(scroller);
    updateOverflow();
    return () => observer.disconnect();
  }, []);
  // Once captured, an untouched fill column takes the container's spare width, so refitting follows the Columns
  // panel, saved-view restores, navigation and container changes. A fill width the user chose stays until reset.
  const visibleColumnDefs = [
    ...columnOrder.flatMap((id) => columns.filter((column) => column.id === id)),
    ...columns.filter((column) => column.id === undefined || !columnOrder.includes(column.id)),
  ].filter((column) => column.id !== undefined && columnVisibility[column.id] !== false);
  const sizeOf = (column: (typeof columns)[number]) =>
    clamp(
      (column.id === undefined ? undefined : storedSizing[column.id]) ?? column.size ?? 150,
      column.minSize ?? 20,
      column.maxSize ?? Number.MAX_SAFE_INTEGER,
    );
  const fillDef = visibleColumnDefs.find((column) => column.meta?.widthMode === "fill");
  const effectiveSizing: ColumnSizingState =
    capturedLayout && fillDef?.id !== undefined && userSizedFillId !== fillDef.id && capturingFillId !== fillDef.id
      ? {
          ...storedSizing,
          [fillDef.id]: clamp(
            containerWidth -
              visibleColumnDefs.filter((column) => column !== fillDef).reduce((sum, column) => sum + sizeOf(column), 0),
            fillDef.minSize ?? 20,
            fillDef.maxSize ?? Number.MAX_SAFE_INTEGER,
          ),
        }
      : storedSizing;
  const hasWidthModes = columns.some((column) => column.meta?.widthMode);

  const onColumnSizingChange = (updater: Updater<ColumnSizingState>) => {
    const next = functionalUpdate(updater, effectiveSizing);
    const pending = pendingFillResize.current;
    if (pending && Math.abs((next[pending.id] ?? pending.size) - pending.size) >= 0.01) {
      setUserSizedFillId(pending.id);
      pendingFillResize.current = null;
    } else if (userSizedFillId !== null && next[userSizedFillId] === undefined) {
      // A reset dropped the user's fill width.
      setUserSizedFillId(null);
    }
    setCapturingFillId(null);
    setStoredSizing(next);
  };

  // Capture by identity: selection and presentation cells need not have resize handles.
  const prepareResize = (table: Table<typeof tableListFeatures, TDocument>, element: HTMLElement) => {
    const visibleColumns = table.getVisibleLeafColumns();
    const fillColumn = visibleColumns.find((column) => column.columnDef.meta?.widthMode === "fill");
    const resizingFill = fillColumn && element.closest("th")?.dataset.columnId === fillColumn.id;
    if (!hasWidthModes || capturedLayout) {
      pendingFillResize.current = resizingFill ? { id: fillColumn.id, size: fillColumn.getSize() } : null;
      return true;
    }
    const headers = new Map(
      Array.from(element.closest("tr")?.querySelectorAll<HTMLTableCellElement>("th[data-column-id]") ?? []).map(
        (header) => [header.dataset.columnId, header],
      ),
    );
    const captured: [string, number][] = [];
    for (const column of visibleColumns) {
      const header = headers.get(column.id);
      if (!header) {
        console.warn(`Missing rendered header for column ${column.id}; cancelling column resize`);
        pendingFillResize.current = null;
        return false;
      }
      captured.push([
        column.id,
        Math.min(
          column.columnDef.maxSize ?? Number.MAX_SAFE_INTEGER,
          Math.max(column.columnDef.minSize ?? 20, header.getBoundingClientRect().width),
        ),
      ]);
    }
    const sizes = Object.fromEntries(captured);
    // Commit the capture before the resize handler that follows reads the column sizes.
    flushSync(() => {
      setStoredSizing(sizes);
      setCapturedLayout(true);
      setCapturingFillId(resizingFill ? fillColumn.id : null);
    });
    pendingFillResize.current = resizingFill ? { id: fillColumn.id, size: fillColumn.getSize() } : null;
    return true;
  };

  const resetColumn = (table: Table<typeof tableListFeatures, TDocument>, columnId: string) => {
    if (hasWidthModes || capturedLayout) {
      table.resetColumnSizing(true);
      setCapturedLayout(false);
      setUserSizedFillId(null);
      pendingFillResize.current = null;
    } else {
      table.getColumn(columnId)?.resetSize();
    }
  };

  return {
    columnSizing: effectiveSizing,
    onColumnSizingChange,
    capturedLayout,
    overflowing,
    hasWidthModes,
    observeContainer,
    observeTable,
    prepareResize,
    resetColumn,
  };
}
