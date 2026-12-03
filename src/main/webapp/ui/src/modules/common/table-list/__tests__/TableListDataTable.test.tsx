import { Temporal } from "@js-temporal/polyfill";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import { getIndexOfTableCell } from "@/__tests__/tableQueries";
import type { CollectionConfig } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { formatDateTime } from "@/modules/common/i18n/localeFormat";
import commonEnglish from "@/modules/common/i18n/locales/en-US/common.json";
import { TableList } from "../TableList";
import { config, firstPage, records, type TestRecord } from "./fixtures/tableList";

const checkboxForRow = (title: string) =>
  within(screen.getByRole("row", { name: (accessibleName) => accessibleName.includes(title) })).getByRole("checkbox");

describe("TableList data table", () => {
  it("renders a standardized card-only presentation with full-width custom fields and footer actions", async () => {
    const { container } = render(
      <TableList
        config={config}
        rows={[records[0]]}
        getRowId={(row) => row.id}
        presentations={{ table: false, cards: "all" }}
        uiColumns={[
          {
            id: "summary",
            label: "Summary",
            item: { fullWidth: true },
            renderCell: (row) => <p>{`${row.owner} scored ${row.score}`}</p>,
          },
        ]}
        rowActions={{
          id: "actions",
          label: "Actions",
          renderCell: ({ row }) => <button type="button">{`Open ${row.title}`}</button>,
          renderInteraction: () => null,
        }}
        features={{ filtering: false, sorting: false, pagination: false, columns: false }}
      />,
    );

    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    const cardView = screen.getByRole("region", { name: "common:tableList.cardView" });
    const card = within(cardView).getByRole("article", { name: "Alpha" });
    expect(within(card).getByText("Ada scored 8").closest("dd")?.parentElement).toHaveClass("col-span-full");
    expect(within(card).getByRole("button", { name: "Open Alpha" }).closest("footer")).toBeInTheDocument();
    await expectAccessible(container);
  });

  it("formats a card title that is not a column like the field's column", async () => {
    const dateTitleConfig = {
      ...config,
      useAsTitle: "modifiedAt",
      fields: config.fields.map((field) => (field.name === "modifiedAt" ? { ...field, list: false as const } : field)),
    } as unknown as typeof config;
    await renderWithRealI18n(
      <TableList
        config={dateTitleConfig}
        rows={[records[0]]}
        getRowId={(row) => row.id}
        presentations={{ table: false, cards: "all" }}
        features={{ filtering: false, sorting: false, pagination: false, columns: false }}
      />,
      { resources: { common: commonEnglish }, defaultNS: "common" },
    );

    expect(screen.getByRole("article", { name: formatDateTime(records[0].modifiedAt, "en-US") })).toBeVisible();
  });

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

  it("keeps remote rows in server order when a header sort changes aria-sort", async () => {
    const user = userEvent.setup();
    const serverRows = [records[2], records[0], records[1]];
    const renderedTitles = () =>
      within(screen.getByRole("table"))
        .getAllByRole("row")
        .slice(1)
        .map((row) => within(row).getAllByRole("cell")[0].textContent);

    function Harness() {
      const [sorting, setSorting] = useState<readonly { field: keyof TestRecord; direction: "asc" | "desc" }[]>([]);
      return (
        <TableList
          config={config}
          rows={serverRows}
          getRowId={(row) => row.id}
          features={{
            filtering: false,
            sorting: { value: sorting, onChange: setSorting },
            pagination: false,
            columns: false,
          }}
        />
      );
    }

    render(<Harness />);
    const titleHeader = screen.getByRole("columnheader", { name: "tableListExamples:fields.title" });
    expect(titleHeader).toHaveAttribute("aria-sort", "none");
    expect(renderedTitles()).toEqual(["Gamma", "Alpha", "Beta"]);

    await user.click(within(titleHeader).getByRole("button", { name: "common:tableList.actions.sortBy" }));

    expect(titleHeader).toHaveAttribute("aria-sort", "ascending");
    expect(renderedTitles()).toEqual(["Gamma", "Alpha", "Beta"]);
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

  it("updates remote cells when visible columns change without new rows", async () => {
    const user = userEvent.setup();

    function Harness() {
      const [columns, setColumns] = useState(config.defaultColumns);
      return (
        <TableList
          config={config}
          rows={records}
          getRowId={(row) => row.id}
          features={{
            filtering: false,
            sorting: false,
            pagination: false,
            columns: { value: columns, onChange: setColumns },
          }}
        />
      );
    }

    render(<Harness />);
    expect(screen.getByRole("cell", { name: "Grace" })).toBeVisible();

    await user.click(screen.getByRole("button", { name: "common:tableList.toolbar.columns" }));
    await user.click(screen.getAllByRole("button", { name: "common:tableList.actions.hideColumn" })[1]);

    expect(screen.queryByRole("cell", { name: "Grace" })).not.toBeInTheDocument();
    expect(screen.getByRole("cell", { name: "Beta" })).toBeVisible();
  });

  it("searches target fields in a client-side to-many relationship", () => {
    type RelatedRecord = {
      id: string;
      title: string;
      targets: { relationTo: "people"; value: readonly { name: string }[] };
    };
    const relationshipConfig = resolveCollectionConfig<RelatedRecord>({
      slug: "relatedRecords",
      idField: "id",
      labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
      useAsTitle: "title",
      defaultColumns: ["title"],
      listSearchableFields: ["targets.name"],
      fields: [
        { name: "id", type: "text", labelKey: "tableListExamples:fields.id", list: false },
        { name: "title", type: "text", labelKey: "tableListExamples:fields.title" },
        {
          name: "targets",
          type: "relationship",
          relationTo: "people",
          hasMany: true,
          labelKey: "tableListExamples:fields.collaborators",
          list: false,
        },
      ],
    } satisfies CollectionConfig<RelatedRecord>);
    const relatedRows: readonly RelatedRecord[] = [
      { id: "1", title: "Matching", targets: { relationTo: "people", value: [{ name: "Ada" }] } },
      { id: "2", title: "Other", targets: { relationTo: "people", value: [{ name: "Grace" }] } },
    ];

    render(
      <TableList<RelatedRecord>
        config={relationshipConfig}
        rows={relatedRows}
        getRowId={(row) => row.id}
        clientSide
        features={{
          filtering: { value: { search: "ada", expression: null }, onChange: vi.fn() },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    expect(screen.getByRole("cell", { name: "Matching" })).toBeVisible();
    expect(screen.queryByRole("cell", { name: "Other" })).not.toBeInTheDocument();
  });

  it("sorts a client-side relationship-target column by the target value", () => {
    type BookedRecord = {
      id: string;
      title: string;
      booker: { relationTo: "people"; value: { name: string } };
      bookerName?: string;
    };
    const bookedConfig = resolveCollectionConfig<BookedRecord>({
      slug: "bookedRecords",
      idField: "id",
      labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
      useAsTitle: "title",
      defaultColumns: ["title", "bookerName"],
      fields: [
        { name: "id", type: "text", labelKey: "tableListExamples:fields.id", list: false },
        { name: "title", type: "text", labelKey: "tableListExamples:fields.title" },
        {
          name: "booker",
          type: "relationship",
          relationTo: "people",
          hasMany: false,
          labelKey: "tableListExamples:fields.owner",
          list: false,
        },
        {
          name: "bookerName",
          type: "text",
          label: "Booker",
          capabilities: { sortable: true },
          list: { valueSource: { kind: "relationshipTarget", owner: "booker", targetField: "name" } },
        },
      ],
    } satisfies CollectionConfig<BookedRecord>);
    const bookedRows: readonly BookedRecord[] = [
      { id: "1", title: "First", booker: { relationTo: "people", value: { name: "Grace" } } },
      { id: "2", title: "Second", booker: { relationTo: "people", value: { name: "Ada" } } },
      { id: "3", title: "Third", booker: { relationTo: "people", value: { name: "Linus" } } },
    ];

    render(
      <TableList<BookedRecord>
        config={bookedConfig}
        rows={bookedRows}
        getRowId={(row) => row.id}
        clientSide
        features={{
          filtering: false,
          sorting: { value: [{ field: "bookerName", direction: "asc" }], onChange: vi.fn() },
          pagination: false,
          columns: false,
        }}
      />,
    );

    const [headerRow, ...bodyRows] = within(screen.getByRole("table")).getAllByRole("row");
    const bookerIndex = getIndexOfTableCell(headerRow, "Booker");
    const bookerCells = bodyRows.map((row) => within(row).getAllByRole("cell")[bookerIndex].textContent);
    expect(bookerCells).toEqual(["Ada", "Grace", "Linus"]);
  });

  it("sorts a client-side date-time column of instants through its header control", async () => {
    const user = userEvent.setup();
    type TimedRecord = { id: string; title: string; modifiedAt: Temporal.Instant };
    const timedConfig = resolveCollectionConfig<TimedRecord>({
      slug: "timedRecords",
      idField: "id",
      labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
      useAsTitle: "title",
      defaultColumns: ["title", "modifiedAt"],
      fields: [
        { name: "id", type: "text", labelKey: "tableListExamples:fields.id", list: false },
        { name: "title", type: "text", labelKey: "tableListExamples:fields.title" },
        { name: "modifiedAt", type: "dateTime", labelKey: "tableListExamples:fields.modified" },
      ],
    } satisfies CollectionConfig<TimedRecord>);
    const timedRows: readonly TimedRecord[] = [
      { id: "1", title: "Middle", modifiedAt: Temporal.Instant.from("2026-08-02T10:00:00Z") },
      { id: "2", title: "Earlier", modifiedAt: Temporal.Instant.from("2026-08-01T10:00:00Z") },
      { id: "3", title: "Later", modifiedAt: Temporal.Instant.from("2026-08-03T10:00:00Z") },
    ];

    function Harness() {
      const [sorting, setSorting] = useState<readonly { field: keyof TimedRecord; direction: "asc" | "desc" }[]>([]);
      return (
        <TableList<TimedRecord>
          config={timedConfig}
          rows={timedRows}
          getRowId={(row) => row.id}
          clientSide
          features={{
            filtering: false,
            sorting: { value: sorting, onChange: setSorting },
            pagination: false,
            columns: false,
          }}
        />
      );
    }

    render(<Harness />);
    const modifiedHeader = screen.getByRole("columnheader", { name: "tableListExamples:fields.modified" });
    await user.click(within(modifiedHeader).getByRole("button", { name: "common:tableList.actions.sortBy" }));

    expect(modifiedHeader).toHaveAttribute("aria-sort", "descending");
    const titles = within(screen.getByRole("table"))
      .getAllByRole("row")
      .slice(1)
      .map((row) => within(row).getAllByRole("cell")[0].textContent);
    expect(titles).toEqual(["Later", "Middle", "Earlier"]);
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
