import { Temporal } from "@js-temporal/polyfill";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { getIndexOfTableCell } from "@/__tests__/tableQueries";
import type { CollectionConfig } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { TableList } from "../TableList";
import { config, records, type TestRecord } from "./fixtures/tableList";

describe("TableList table view", () => {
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

  it("sorts a client-side date-time column of instants through its header control, with blank values together", async () => {
    const user = userEvent.setup();
    type TimedRecord = { id: string; title: string; modifiedAt?: Temporal.Instant | null };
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
      { id: "2", title: "Null", modifiedAt: null },
      { id: "3", title: "Earlier", modifiedAt: Temporal.Instant.from("2026-08-01T10:00:00Z") },
      { id: "4", title: "Omitted" },
      { id: "5", title: "Later", modifiedAt: Temporal.Instant.from("2026-08-03T10:00:00Z") },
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
    expect(titles).toEqual(["Later", "Middle", "Earlier", "Null", "Omitted"]);
  });
});
