import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import commonEnglish from "@/modules/common/i18n/locales/en-US/common.json";
import { TableList } from "../TableList";
import { config, firstPage, records } from "./fixtures/tableList";

const checkboxForRow = (title: string) =>
  within(screen.getByRole("row", { name: (accessibleName) => accessibleName.includes(title) })).getByRole("checkbox");

describe("TableList selection", () => {
  it("supports row and current-page selection from cards", async () => {
    const user = userEvent.setup();

    function Harness() {
      const [selectedRowIds, setSelectedRowIds] = useState<ReadonlySet<string>>(new Set(["3"]));
      return (
        <TableList
          config={config}
          rows={records.slice(0, 2)}
          getRowId={(row) => row.id}
          presentations={{ table: false, cards: "all" }}
          features={{ filtering: false, sorting: false, pagination: false, columns: false }}
          selection={{
            value: selectedRowIds,
            onChange: setSelectedRowIds,
            maximumCount: 1000,
            getRowLabel: (row) => row.title,
            renderActions: ({ selectedRowIds: ids }) => <span>{Array.from(ids).sort().join(",")}</span>,
          }}
        />
      );
    }

    render(<Harness />);
    await user.click(within(screen.getByRole("article", { name: "Alpha" })).getByRole("checkbox"));
    expect(screen.getByText("1,3")).toBeVisible();

    await user.click(screen.getByRole("checkbox", { name: "common:tableList.selection.selectAllPage" }));
    expect(screen.getByText("1,2,3")).toBeVisible();
  });

  it("selects and clears only the visible rows while retaining unloaded IDs", async () => {
    const user = userEvent.setup();

    function Harness() {
      const [selectedRowIds, setSelectedRowIds] = useState<ReadonlySet<string>>(new Set(["3"]));
      return (
        <TableList
          config={config}
          rows={records.slice(0, 2)}
          getRowId={(row) => row.id}
          features={{ filtering: false, sorting: false, pagination: false, columns: false }}
          selection={{
            value: selectedRowIds,
            onChange: setSelectedRowIds,
            maximumCount: 1000,
            getRowLabel: (row) => row.title,
            renderActions: ({ selectedRowIds: actionIds }) => <span>{Array.from(actionIds).sort().join(",")}</span>,
          }}
        />
      );
    }

    render(<Harness />);
    const table = screen.getByRole("table");
    const headerCheckbox = within(table).getAllByRole("checkbox")[0];
    const alphaCheckbox = checkboxForRow("Alpha");

    await user.click(alphaCheckbox);
    expect(headerCheckbox).toHaveAttribute("aria-checked", "mixed");

    await user.click(headerCheckbox);
    expect(screen.getByText("1,2,3")).toBeVisible();
    expect(headerCheckbox).toBeChecked();

    await user.click(headerCheckbox);
    expect(screen.getByText("3")).toBeVisible();
    expect(headerCheckbox).not.toBeChecked();
  });

  it("keeps selection across remote pages and restores selected row states", async () => {
    const user = userEvent.setup();

    function Harness() {
      const [selectedRowIds, setSelectedRowIds] = useState<ReadonlySet<string>>(new Set());
      const [page, setPage] = useState(firstPage);
      const pageRows = page.pageIndex === 0 ? records.slice(0, 2) : records.slice(2);
      return (
        <TableList
          config={config}
          rows={pageRows}
          getRowId={(row) => row.id}
          features={{
            filtering: false,
            sorting: false,
            pagination: { value: page, rowCount: records.length, onChange: setPage },
            columns: false,
          }}
          selection={{
            value: selectedRowIds,
            onChange: setSelectedRowIds,
            maximumCount: 1000,
            renderActions: ({ selectedRowIds: actionIds }) => <span>{`${actionIds.size} selected IDs`}</span>,
          }}
        />
      );
    }

    render(<Harness />);
    await user.click(checkboxForRow("Alpha"));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.nextPage" }));
    await user.click(checkboxForRow("Gamma"));
    expect(screen.getByText("2 selected IDs")).toBeVisible();

    await user.click(screen.getByRole("button", { name: "common:tableList.actions.previousPage" }));
    expect(checkboxForRow("Alpha")).toBeChecked();
    expect(checkboxForRow("Beta")).not.toBeChecked();
  });

  it("shows singular and plural selected-row counts and clears the full selection", async () => {
    const user = userEvent.setup();

    function Harness() {
      const [selectedRowIds, setSelectedRowIds] = useState<ReadonlySet<string>>(new Set(["1"]));
      return (
        <TableList
          config={config}
          rows={records.slice(0, 2)}
          getRowId={(row) => row.id}
          features={{ filtering: false, sorting: false, pagination: false, columns: false }}
          selection={{
            value: selectedRowIds,
            onChange: setSelectedRowIds,
            maximumCount: 1000,
            renderActions: () => null,
          }}
        />
      );
    }

    await renderWithRealI18n(<Harness />, {
      resources: { common: commonEnglish },
      defaultNS: "common",
    });
    expect(screen.getByText("1 row selected")).toBeVisible();

    await user.click(checkboxForRow("Beta"));
    expect(screen.getByText("2 rows selected")).toBeVisible();

    await user.click(screen.getByRole("button", { name: "Clear selection" }));
    expect(screen.queryByRole("region", { name: "Selected rows actions" })).not.toBeInTheDocument();
  });

  it("enforces the selection limit while keeping selected rows removable", async () => {
    const user = userEvent.setup();
    const selectedOffPage = Array.from({ length: 999 }, (_, index) => `off-page-${index}`);

    function Harness() {
      const [selectedRowIds, setSelectedRowIds] = useState<ReadonlySet<string>>(new Set(selectedOffPage));
      return (
        <TableList
          config={config}
          rows={records.slice(0, 2)}
          getRowId={(row) => row.id}
          features={{ filtering: false, sorting: false, pagination: false, columns: false }}
          selection={{
            value: selectedRowIds,
            onChange: setSelectedRowIds,
            maximumCount: 1000,
            renderActions: () => null,
          }}
        />
      );
    }

    await renderWithRealI18n(<Harness />, {
      resources: { common: commonEnglish },
      defaultNS: "common",
    });
    const table = screen.getByRole("table");
    const headerCheckbox = within(table).getAllByRole("checkbox")[0];
    const alphaCheckbox = checkboxForRow("Alpha");
    const betaCheckbox = checkboxForRow("Beta");
    expect(headerCheckbox).toHaveAttribute("aria-disabled", "true");

    await user.click(alphaCheckbox);
    expect(alphaCheckbox).toBeChecked();
    expect(alphaCheckbox).not.toHaveAttribute("aria-disabled", "true");
    expect(betaCheckbox).toHaveAttribute("aria-disabled", "true");
    expect(screen.getByText("You can select up to 1,000 rows.")).toBeVisible();

    await user.click(alphaCheckbox);
    expect(alphaCheckbox).not.toBeChecked();
    expect(betaCheckbox).not.toHaveAttribute("aria-disabled", "true");
  });

  it("prevents selection changes while selection is disabled", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={config}
        rows={records.slice(0, 2)}
        getRowId={(row) => row.id}
        features={{ filtering: false, sorting: false, pagination: false, columns: false }}
        selection={{
          value: new Set(["1"]),
          onChange,
          disabled: true,
          maximumCount: 1000,
          renderActions: () => null,
        }}
      />,
    );

    const table = screen.getByRole("table");
    within(table)
      .getAllByRole("checkbox")
      .forEach((checkbox) => {
        expect(checkbox).toHaveAttribute("aria-disabled", "true");
      });
    const clear = screen.getByRole("button", { name: "common:tableList.selection.clear" });
    expect(clear).toBeDisabled();
    await user.click(clear);
    expect(onChange).not.toHaveBeenCalled();
  });
});
