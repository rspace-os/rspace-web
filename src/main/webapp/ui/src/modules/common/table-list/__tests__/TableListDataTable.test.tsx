import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { TableList } from "../TableList";
import { config, records, type TestRecord } from "./fixtures/tableList";

describe("TableList data table", () => {
  it("supplies the filtered, sorted, and paginated row model to a custom presentation", () => {
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        clientSide
        renderRows={(visibleRows) => (
          <ol aria-label="Calendar rows">
            {visibleRows.map((row) => (
              <li key={row.id}>{row.title}</li>
            ))}
          </ol>
        )}
        features={{
          filtering: {
            value: {
              search: "ada",
              expression: { kind: "comparison", field: "enabled", operator: "equals", value: true },
            },
            onChange: vi.fn(),
          },
          sorting: { value: [{ field: "modifiedAt", direction: "desc" }], onChange: vi.fn() },
          pagination: { value: { pageIndex: 0, pageSize: 1 }, rowCount: records.length, onChange: vi.fn() },
          columns: false,
        }}
      />,
    );

    const calendar = screen.getByRole("list", { name: "Calendar rows" });
    expect(within(calendar).getByRole("listitem")).toHaveTextContent("Gamma");
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });

  it("calls renderRows only with rows, and shows the loading, empty and error states around it", () => {
    const renderRows = vi.fn((rows: readonly TestRecord[]) => <p>{`${rows.length} rows`}</p>);
    const props = {
      config,
      rows: [] as readonly TestRecord[],
      getRowId: (row: TestRecord) => row.id,
      renderRows,
      features: { filtering: false, sorting: false, pagination: false, columns: false } as const,
    };
    const { rerender } = render(<TableList {...props} status="loading" />);
    expect(screen.getByRole("region", { name: "common:tableList.view" })).toHaveAttribute("aria-busy", "true");
    expect(renderRows).not.toHaveBeenCalled();

    rerender(<TableList {...props} />);
    expect(screen.getByText("common:tableList.empty.title")).toBeVisible();
    expect(renderRows).not.toHaveBeenCalled();

    rerender(<TableList {...props} renderRowsWhenEmpty />);
    expect(renderRows).toHaveBeenLastCalledWith([]);
    expect(screen.getByText("0 rows")).toBeVisible();

    renderRows.mockClear();
    rerender(<TableList {...props} renderRowsWhenEmpty status="error" error={new Error("Down")} />);
    expect(screen.getByText("common:tableList.error.title")).toBeVisible();
    expect(renderRows).not.toHaveBeenCalled();
  });
});
