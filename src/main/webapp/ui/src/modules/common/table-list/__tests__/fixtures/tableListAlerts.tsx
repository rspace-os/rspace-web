import { screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { createTableListAlertsStore, type TableListAlertsStore } from "@/modules/common/stores/tableListAlertsStore";
import { TableList, type TableListAlert, useTableListAlerts } from "../../TableList";
import { config, emptyFilters, records, type TestRecord } from "./tableList";

/** A table that pushes from its row actions, optionally nesting another table in its one row. */
export function PushingTable({
  name,
  alertsStore,
  rows = records,
  filtering = false,
  nested,
  nestedFirst = false,
  undoable = false,
}: {
  name: string;
  alertsStore?: TableListAlertsStore;
  rows?: readonly TestRecord[];
  filtering?: boolean;
  nested?: ReactNode;
  /** Renders the nested table before the row's own button. */
  nestedFirst?: boolean;
  /** Gives the pushed alerts an Undo that returns focus to the row. */
  undoable?: boolean;
}) {
  return (
    <TableList
      alertsStore={alertsStore}
      config={config}
      rows={rows}
      getRowId={(row) => row.id}
      presentations={{ table: "all", cards: false }}
      features={{
        filtering: filtering ? { value: emptyFilters, onChange: () => undefined } : false,
        sorting: false,
        pagination: false,
        columns: false,
      }}
      rowActions={{
        id: "actions",
        label: "Actions",
        renderCell: ({ row }) => (
          <>
            {nestedFirst ? nested : null}
            <ReportButton name={name} row={row} undoable={undoable} />
            {nestedFirst ? null : nested}
          </>
        ),
        renderInteraction: () => null,
      }}
    />
  );
}

function ReportButton({ name, row, undoable }: { name: string; row: TestRecord; undoable: boolean }) {
  const alerts = useTableListAlerts();
  return (
    <button
      type="button"
      onClick={() =>
        alerts.push({
          id: `${name}-${row.id}`,
          message: `${name} changed ${row.title}.`,
          ...(undoable ? { undo: { run: async () => undefined, focusRowId: row.id } } : {}),
        })
      }
    >
      {`Report ${row.title} to ${name}`}
    </button>
  );
}

export function storeWith(...alerts: TableListAlert[]) {
  const store = createTableListAlertsStore();
  store.getState().push(...alerts);
  return store;
}

export function alertList() {
  return screen.getByRole("list", { name: "common:tableList.alerts.label" });
}
