import { FlexRender } from "@tanstack/react-table";
import { type ReactNode, useId } from "react";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Table, TableBody, TableCell, TableHeader, TableRow } from "@/modules/common/ui/table";
import { cn } from "@/modules/common/utils/cn";
import type { useTableListTable } from "../hooks/useTableListTable";
import type { TableListPresentationVisibility } from "../types";
import { selectionColumnId } from "../utils/features";
import { type BodyState, presentationClass } from "../utils/presentation";
import { TableListHeaderCell } from "./TableListHeaderCell";

type TableListTable<TDocument extends Record<string, unknown>> = ReturnType<typeof useTableListTable<TDocument>>;

/** The table presentation of a table list: resizable headers and one row per document. */
export function TableListTableView<TDocument extends Record<string, unknown>>({
  table,
  rowModel,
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
  const visibleColumns = table.getVisibleLeafColumns();
  const colSpan = Math.max(visibleColumns.length, 1);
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
              <TableCell
                key={cell.id}
                className={cn(
                  "overflow-hidden py-2 text-ellipsis",
                  cell.column.id === "actions" &&
                    "sticky right-0 z-10 bg-background group-hover/row:bg-[color-mix(in_oklab,var(--color-muted)_40%,var(--color-background))] group-data-[state=selected]/row:bg-[color-mix(in_oklab,var(--color-primary)_10%,var(--color-background))]",
                )}
              >
                {cell.column.id === selectionColumnId ? (
                  renderRowSelection(row.id, row.original)
                ) : (
                  <FlexRender cell={cell} />
                )}
              </TableCell>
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
    <div className={presentationClass(presentation)}>
      <Table
        aria-label={label}
        aria-busy={busy}
        className="table-fixed min-w-full"
        style={{ width: table.getTotalSize() }}
      >
        <colgroup>
          {visibleColumns.map((column) => (
            <col key={column.id} style={{ width: column.getSize() }} />
          ))}
        </colgroup>
        <TableHeader>
          <table.Subscribe selector={(state) => state.columnResizing}>
            {(columnResizing) =>
              table.getHeaderGroups().map((group) => (
                <TableRow key={group.id} className="hover:bg-transparent">
                  {group.headers.map((header) => (
                    <TableListHeaderCell
                      key={header.id}
                      header={header}
                      resizeId={resizeId}
                      resizeOffset={
                        columnResizing.isResizingColumn === header.column.id ? (columnResizing.deltaOffset ?? 0) : 0
                      }
                      selectAllControl={selectAllControl}
                      onResize={resizeColumn}
                    />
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
