import type { Namespace } from "i18next";
import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { cn } from "@/modules/common/utils/cn";
import { useTableListSelection } from "../hooks/useTableListSelection";
import { useTableListTable } from "../hooks/useTableListTable";
import type { TableListProps, TableListStatus } from "../types";
import type { BodyState } from "../utils/presentation";
import { TableListCardView } from "./TableListCardView";
import { TableListPagination } from "./TableListPagination";
import { TableListSelectionBar } from "./TableListSelectionBar";
import { TableListEmptyState, TableListErrorState } from "./TableListStates";
import { TableListTableView } from "./TableListTableView";

const noUiColumns = [] as const;

function bodyStateFor(status: TableListStatus, rowCount: number, rowsWhenEmpty: boolean): BodyState {
  if (status === "loading") return "loading";
  if (status === "error") return "error";
  if (rowCount === 0 && !rowsWhenEmpty) return "empty";
  return "rows";
}

type TableListDataTableProps<TDocument extends Record<string, unknown>> = Pick<
  TableListProps<TDocument>,
  | "stickyActions"
  | "config"
  | "rows"
  | "getRowId"
  | "features"
  | "clientSide"
  | "status"
  | "error"
  | "onRowOpen"
  | "reserveEmptyRows"
  | "selection"
  | "uiColumns"
  | "presentations"
  | "renderRows"
  | "renderRowsWhenEmpty"
  | "emptyDescription"
> & {
  collectionLabel: string;
};

export function TableListDataTable<TDocument extends Record<string, unknown>>({
  config,
  stickyActions = "always",
  rows,
  getRowId,
  features,
  clientSide = false,
  status = "idle",
  error,
  onRowOpen,
  collectionLabel,
  reserveEmptyRows = true,
  selection,
  uiColumns = noUiColumns,
  presentations,
  renderRows,
  renderRowsWhenEmpty = false,
  emptyDescription,
}: TableListDataTableProps<TDocument>) {
  if (selection && (!Number.isFinite(selection.maximumCount) || selection.maximumCount < 1)) {
    throw new Error("Table-list selection maximumCount must be positive");
  }
  const tablePresentation = presentations?.table ?? "all";
  const cardPresentation = presentations?.cards ?? false;
  if (!renderRows && tablePresentation === false && cardPresentation === false) {
    throw new Error("TableList must enable at least one presentation");
  }
  const { t } = useTranslation<Namespace>("common");
  const { table, rowModel, visibleRows, visibleRowIds, sizing } = useTableListTable({
    config,
    rows,
    getRowId,
    features,
    clientSide,
    hasSelection: selection !== undefined,
    onRowOpen,
    uiColumns,
  });
  const { selectAllControl, renderRowSelection, isSelected } = useTableListSelection(selection, visibleRowIds);

  const viewLabel = t("tableList.view", { collection: collectionLabel });
  const busy = status === "loading" || status === "refreshing";
  const bodyState = bodyStateFor(status, rowModel.rows.length, renderRows ? renderRowsWhenEmpty : false);
  const notice =
    bodyState === "error" ? (
      <TableListErrorState error={error} />
    ) : bodyState === "empty" ? (
      <TableListEmptyState description={emptyDescription} />
    ) : null;

  const customRows = (render: (rows: readonly TDocument[]) => ReactNode): ReactNode => {
    switch (bodyState) {
      case "loading":
        return (
          <div className="space-y-3 py-3">
            {Array.from({ length: 4 }, (_, index) => (
              <Skeleton key={index} className="h-12 w-full rounded-sm" />
            ))}
          </div>
        );
      case "rows":
        return render(visibleRows);
      case "error":
      case "empty":
        return notice;
    }
  };

  return (
    <div
      className={cn("@container/table-list overflow-hidden", selection && selection.value.size > 0 && "pb-24 sm:pb-20")}
    >
      {renderRows ? (
        <section aria-label={viewLabel} aria-busy={busy} className={reserveEmptyRows ? "min-h-90" : undefined}>
          {customRows(renderRows)}
        </section>
      ) : null}
      {!renderRows && tablePresentation !== false ? (
        <TableListTableView
          table={table}
          rowModel={rowModel}
          sizing={sizing}
          stickyActions={stickyActions}
          presentation={tablePresentation}
          label={viewLabel}
          busy={busy}
          bodyState={bodyState}
          notice={notice}
          reserveEmptyRows={reserveEmptyRows}
          selectAllControl={selectAllControl}
          renderRowSelection={renderRowSelection}
          isSelected={isSelected}
        />
      ) : null}
      {!renderRows && cardPresentation !== false ? (
        <TableListCardView
          config={config}
          rowModel={rowModel}
          presentation={cardPresentation}
          label={t("tableList.cardView", { collection: collectionLabel })}
          refreshing={status === "refreshing"}
          bodyState={bodyState}
          notice={notice}
          reserveEmptyRows={reserveEmptyRows}
          selectAllControl={selectAllControl}
          renderRowSelection={renderRowSelection}
          isSelected={isSelected}
        />
      ) : null}
      {status === "refreshing" ? (
        <div role="status" className="border-t bg-muted/30 px-3 py-1.5 text-xs text-foreground">
          {t("tableList.refreshing")}
        </div>
      ) : null}
      {features.pagination !== false ? (
        <TableListPagination
          value={features.pagination.value}
          rowCount={clientSide ? table.getPrePaginatedRowModel().rows.length : features.pagination.rowCount}
          hasNextPage={clientSide ? undefined : features.pagination.hasNextPage}
          pageRowCount={rowModel.rows.length}
          limits={config.pagination?.limits}
          onChange={features.pagination.onChange}
        />
      ) : null}
      {selection && selection.value.size > 0 ? <TableListSelectionBar selection={selection} /> : null}
    </div>
  );
}
