import { FlexRender } from "@tanstack/react-table";
import { Fragment, type ReactNode, useId } from "react";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/modules/common/ui/table";
import { cn } from "@/modules/common/utils/cn";
import type { useTableListTable } from "../hooks/useTableListTable";
import type { TableListPresentationVisibility, TableListProps } from "../types";
import { selectionColumnId } from "../utils/features";
import { type BodyState, presentationClass } from "../utils/presentation";
import { TableListHeaderCell } from "./TableListHeaderCell";

type TableListTable<TDocument extends Record<string, unknown>> = ReturnType<typeof useTableListTable<TDocument>>;

/** The table presentation of a table list: resizable headers and one row per document. */
export function TableListTableView<TDocument extends Record<string, unknown>>({
  table,
  rowModel,
  sizing,
  stickyActions,
  presentation,
  label,
  busy,
  bodyState,
  notice,
  reserveEmptyRows,
  selectAllControl,
  renderRowSelection,
  isSelected,
}: {
  table: TableListTable<TDocument>["table"];
  rowModel: TableListTable<TDocument>["rowModel"];
  sizing: TableListTable<TDocument>["sizing"];
  stickyActions: NonNullable<TableListProps<TDocument>["stickyActions"]>;
  presentation: Exclude<TableListPresentationVisibility, false>;
  label: string;
  busy: boolean;
  bodyState: BodyState;
  notice: ReactNode;
  reserveEmptyRows: boolean;
  selectAllControl: ReactNode | undefined;
  renderRowSelection: (rowId: string, row: TDocument) => ReactNode;
  isSelected: (rowId: string) => boolean;
}) {
  const resizeId = useId();
  const { capturedLayout, overflowing, hasWidthModes } = sizing;
  const visibleColumns = table.getVisibleLeafColumns();
  const totalWidth = table.getTotalSize();
  const pinActions = stickyActions === "always" || !overflowing;
  const spacerBeforeId = visibleColumns.some((column) => column.id === "actions")
    ? "actions"
    : visibleColumns.at(-1)?.id;
  const intrinsicWidths = hasWidthModes && !capturedLayout;
  const colSpan = Math.max(visibleColumns.length + (capturedLayout ? 1 : 0), 1);
  const resizeColumn = (columnId: string, size: number) =>
    table.setColumnSizing((current) => ({ ...current, [columnId]: size }));

  const body = (): ReactNode => {
    switch (bodyState) {
      case "loading":
        return Array.from({ length: 5 }, (_, index) => (
          <TableRow key={index}>
            <TableCell colSpan={colSpan}>
              <Skeleton className="h-5 w-full rounded-sm" />
            </TableCell>
          </TableRow>
        ));
      case "rows":
        return rowModel.rows.map((row) => (
          <TableRow
            key={row.id}
            data-state={isSelected(row.id) ? "selected" : undefined}
            className="group/row hover:bg-muted/40 data-[state=selected]:bg-primary/10"
          >
            {row.getVisibleCells().map((cell) => (
              <Fragment key={cell.id}>
                {capturedLayout && cell.column.id === spacerBeforeId ? (
                  <TableCell role="presentation" className="p-0" />
                ) : null}
                <TableCell
                  className={cn(
                    "overflow-hidden py-2 text-ellipsis",
                    cell.column.id === "actions" &&
                      pinActions &&
                      "sticky right-0 z-10 bg-background group-hover/row:bg-[color-mix(in_oklab,var(--color-muted)_40%,var(--color-background))] group-data-[state=selected]/row:bg-[color-mix(in_oklab,var(--color-primary)_10%,var(--color-background))]",
                  )}
                >
                  {cell.column.id === selectionColumnId ? (
                    renderRowSelection(row.id, row.original)
                  ) : (
                    <FlexRender cell={cell} />
                  )}
                </TableCell>
              </Fragment>
            ))}
          </TableRow>
        ));
      case "error":
      case "empty":
        return (
          <TableRow>
            <TableCell colSpan={colSpan} className={bodyState === "empty" && reserveEmptyRows ? "h-90" : "h-40"}>
              {notice}
            </TableCell>
          </TableRow>
        );
    }
  };

  return (
    <div
      ref={sizing.observeContainer}
      className={cn(presentationClass(presentation), "[&>[data-slot=table-container]]:scroll-pr-3")}
    >
      <Table
        ref={sizing.observeTable}
        aria-label={label}
        aria-busy={busy}
        className={cn(intrinsicWidths ? "table-auto" : "table-fixed", "min-w-full")}
        style={{
          width: intrinsicWidths ? "100%" : totalWidth,
        }}
      >
        <colgroup>
          {visibleColumns.map((column) => (
            <Fragment key={column.id}>
              {capturedLayout && column.id === spacerBeforeId ? <col style={{ width: "auto" }} /> : null}
              <col
                style={{
                  width:
                    intrinsicWidths && column.columnDef.meta?.widthMode === "fill"
                      ? "100%"
                      : intrinsicWidths && column.columnDef.meta?.widthMode === "content"
                        ? "1%"
                        : column.getSize(),
                }}
              />
            </Fragment>
          ))}
        </colgroup>
        <TableHeader>
          <table.Subscribe selector={(state) => state.columnResizing}>
            {(columnResizing) =>
              table.getHeaderGroups().map((group) => (
                <TableRow key={group.id} className="bg-muted/35 hover:bg-muted/35">
                  {group.headers.map((header) => (
                    <Fragment key={header.id}>
                      {capturedLayout && header.column.id === spacerBeforeId ? (
                        <TableHead role="presentation" className="p-0" />
                      ) : null}
                      <TableListHeaderCell
                        header={header}
                        pinActions={pinActions}
                        resizeId={resizeId}
                        resizeOffset={
                          columnResizing.isResizingColumn === header.column.id ? (columnResizing.deltaOffset ?? 0) : 0
                        }
                        selectAllControl={selectAllControl}
                        onResize={resizeColumn}
                        onResizeStart={(element) => sizing.prepareResize(table, element)}
                        onReset={(columnId) => sizing.resetColumn(table, columnId)}
                      />
                    </Fragment>
                  ))}
                </TableRow>
              ))
            }
          </table.Subscribe>
        </TableHeader>
        <TableBody>{body()}</TableBody>
      </Table>
    </div>
  );
}
