import { act, render, renderHook, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Fragment } from "react";
import { describe, expect, it, vi } from "vitest";
import { useRowActionColumn } from "../hooks/useRowActionColumn";
import { TableList } from "../TableList";
import type { TableListRowActions, TableListUiColumn } from "../types";
import { config, records } from "./fixtures/tableList";

type Row = { id: string; title: string };

const getRowId = (row: Row) => row.id;
const alpha: Row = { id: "a", title: "Alpha" };
const beta: Row = { id: "b", title: "Beta" };

function actions() {
  const activators: Record<string, (actionId: string) => void> = {};
  const rowActions: TableListRowActions<Row> = {
    id: "actions",
    label: "Actions",
    renderCell: ({ row, activate }) => {
      activators[row.id] = activate;
      return null;
    },
    renderInteraction: ({ actionId, row, close }) => (
      <button type="button" onClick={close}>{`${actionId} ${row.title}`}</button>
    ),
  };
  return { rowActions, activators };
}

function setup(rowActions: TableListRowActions<Row> | undefined, rows: readonly Row[]) {
  return renderHook((props) => useRowActionColumn(props), {
    initialProps: { rowActions, uiColumns: undefined as readonly TableListUiColumn<Row>[] | undefined, rows, getRowId },
  });
}

/** Renders each row's action cell, which registers its `activate`. */
function renderCells(columns: readonly TableListUiColumn<Row>[] | undefined, rows: readonly Row[]) {
  const column = columns?.at(-1);
  render(
    <div>
      {rows.map((row) => (
        <Fragment key={row.id}>{column?.renderCell(row, row.id)}</Fragment>
      ))}
    </div>,
  );
}

describe("useRowActionColumn", () => {
  it("renders the activated interaction with its row until it closes", async () => {
    const user = userEvent.setup();
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        presentations={{ table: "all", cards: false }}
        features={{ filtering: false, sorting: false, pagination: false, columns: false }}
        rowActions={{
          id: "actions",
          label: "Actions",
          renderCell: ({ row, activate }) => (
            <button type="button" onClick={() => activate("edit")}>{`Edit ${row.title}`}</button>
          ),
          renderInteraction: ({ actionId, row, close }) => (
            <button type="button" onClick={close}>{`Close ${actionId} ${row.title}`}</button>
          ),
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "Edit Beta" }));
    await user.click(screen.getByRole("button", { name: "Close edit Beta" }));

    expect(screen.queryByRole("button", { name: "Close edit Beta" })).not.toBeInTheDocument();
  });

  it("hides the interaction while its row is gone and reopens it with the returning row", () => {
    const { rowActions, activators } = actions();
    const renderInteraction = vi.spyOn(rowActions, "renderInteraction");
    const { result, rerender } = setup(rowActions, [alpha, beta]);
    renderCells(result.current.uiColumns, [alpha, beta]);
    act(() => activators.b("edit"));

    rerender({ rowActions, uiColumns: undefined, rows: [alpha], getRowId });
    expect(result.current.interaction).toBeNull();

    const renamed = { id: "b", title: "Beta renamed" };
    rerender({ rowActions, uiColumns: undefined, rows: [alpha, renamed], getRowId });
    expect(renderInteraction).toHaveBeenLastCalledWith(expect.objectContaining({ actionId: "edit", row: renamed }));
    expect(result.current.interaction).not.toBeNull();
  });
});
