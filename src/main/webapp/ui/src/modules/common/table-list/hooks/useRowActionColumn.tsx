import { type ReactNode, useMemo, useState } from "react";
import type { TableListRowActions, TableListUiColumn } from "../types";

/**
 * Appends the row-action column to `uiColumns` and renders the one active row interaction. An interaction whose row
 * leaves `rows` stays active and reappears, with the fresh row, when a row with that id returns.
 */
export function useRowActionColumn<TDocument>({
  rowActions,
  uiColumns,
  rows,
  getRowId,
}: {
  rowActions: TableListRowActions<TDocument> | undefined;
  uiColumns: readonly TableListUiColumn<TDocument>[] | undefined;
  rows: readonly TDocument[];
  getRowId: (row: TDocument) => string;
}): { uiColumns: readonly TableListUiColumn<TDocument>[] | undefined; interaction: ReactNode } {
  const [active, setActive] = useState<{ actionId: string; rowId: string } | null>(null);
  const columns = useMemo(() => {
    if (!rowActions) return uiColumns;
    return [
      ...(uiColumns ?? []),
      {
        ...rowActions,
        item: { ...rowActions.item, placement: "footer" as const },
        renderCell: (row: TDocument, rowId: string) => (
          // Lets an alert's undo return focus to the row it brings back.
          <div data-table-list-row-actions={rowId} className="contents">
            {rowActions.renderCell({ row, activate: (actionId) => setActive({ actionId, rowId }) })}
          </div>
        ),
      },
    ];
  }, [rowActions, uiColumns]);
  const activeRow = active ? rows.find((row) => getRowId(row) === active.rowId) : undefined;
  const interaction =
    active && activeRow && rowActions
      ? rowActions.renderInteraction({ actionId: active.actionId, row: activeRow, close: () => setActive(null) })
      : null;
  return { uiColumns: columns, interaction };
}
