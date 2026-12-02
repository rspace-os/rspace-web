import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it } from "vitest";
import type { FieldName, SortRule } from "@/modules/common/collection/config";
import { useCreateTableListAlertsStore } from "@/modules/common/stores/tableListAlertsStore";
import { TableList } from "../TableList";
import type { FilterState } from "../types";
import { config, records, type TestRecord } from "./fixtures/tableList";

const changedFilters: FilterState<TestRecord> = {
  search: "Ada",
  expression: { kind: "comparison", field: "owner", operator: "equals", value: "Ada" },
};

function Harness({ hideFilterPanel, alertOnReset }: { hideFilterPanel?: boolean; alertOnReset?: boolean }) {
  const alerts = useCreateTableListAlertsStore();
  const [filters, setFilters] = useState(changedFilters);
  const [sorting, setSorting] = useState<readonly SortRule<TestRecord>[]>([{ field: "title", direction: "asc" }]);
  const [columns, setColumns] = useState<readonly FieldName<TestRecord>[]>(["title", "owner"]);
  return (
    <TableList
      alertsStore={alerts}
      hideFilterPanel={hideFilterPanel}
      config={config}
      rows={records}
      getRowId={(row) => row.id}
      features={{
        filtering: {
          value: filters,
          onChange: (next) => {
            setFilters(next);
            if (alertOnReset) alerts.getState().push({ id: "reset", message: "View reset." });
          },
        },
        sorting: { value: sorting, onChange: setSorting },
        pagination: false,
        columns: { value: columns, onChange: setColumns },
      }}
    />
  );
}

const reset = () => screen.getByRole("button", { name: "common:tableList.actions.resetToDefaults" });
const filtersButton = () => screen.getByRole("button", { name: /^common:tableList\.filters\.(noneApplied|applied)$/ });

describe("TableList focus when a control unmounts", () => {
  it.each([
    ["filters", "its close button", /^common:tableList\.filters\.applied$/, "common:tableList.actions.closeFilters"],
    ["sorting", "its close button", /^common:tableList\.sorting\.applied$/, "common:tableList.actions.closeSorting"],
    ["columns", "its close button", /^common:tableList\.columns\.customised$/, "common:tableList.actions.closeColumns"],
    ["filters", "Apply", /^common:tableList\.filters\.applied$/, "common:tableList.actions.applyFilters"],
  ])("returns focus to the %s button when %s closes its panel", async (_panel, _closer, trigger, close) => {
    const user = userEvent.setup();
    render(<Harness />);
    const button = screen.getByRole("button", { name: trigger });

    await user.click(button);
    await user.click(screen.getByRole("button", { name: close }));

    expect(button).toHaveAttribute("aria-expanded", "false");
    expect(button).toHaveFocus();
  });

  it.each([
    ["the mouse", async (user: ReturnType<typeof userEvent.setup>) => user.click(reset())],
    [
      "Enter",
      async (user: ReturnType<typeof userEvent.setup>) => {
        act(() => reset().focus());
        await user.keyboard("{Enter}");
      },
    ],
  ])("moves focus to Filters when Reset by %s removes the Reset button", async (_how, press) => {
    const user = userEvent.setup();
    render(<Harness />);

    await press(user);

    expect(screen.queryByRole("button", { name: "common:tableList.actions.resetToDefaults" })).not.toBeInTheDocument();
    expect(filtersButton()).toHaveFocus();
  });

  it("closes an open panel on Reset and leaves focus on Filters", async () => {
    const user = userEvent.setup();
    render(<Harness />);
    await user.click(filtersButton());
    expect(filtersButton()).toHaveAttribute("aria-expanded", "true");

    await user.click(reset());

    expect(filtersButton()).toHaveAttribute("aria-expanded", "false");
    expect(filtersButton()).toHaveFocus();
  });

  it("moves focus to the cleared search field after Reset when the filter panel is hidden", async () => {
    const user = userEvent.setup();
    render(<Harness hideFilterPanel />);

    await user.click(reset());

    const search = screen.getByRole("textbox", { name: "common:tableList.search.label" });
    expect(search).toHaveValue("");
    expect(search).toHaveFocus();
  });

  it("keeps focus on Filters over an alert the reset pushes, which is still announced", async () => {
    const user = userEvent.setup();
    render(<Harness alertOnReset />);

    await user.click(reset());

    expect(await screen.findByText("View reset.")).toBeVisible();
    expect(filtersButton()).toHaveFocus();
  });
});

function PageResetHarness() {
  const [search, setSearch] = useState("Ada");
  return (
    <TableList
      config={config}
      rows={records}
      getRowId={(row) => row.id}
      // A page resets through its router, which commits after the click.
      onReset={() => queueMicrotask(() => setSearch(""))}
      features={{
        filtering: { value: { search, expression: null }, onChange: (next) => setSearch(next.search) },
        sorting: false,
        pagination: false,
        columns: false,
      }}
    />
  );
}

describe("TableList focus after a page's own reset", () => {
  it("ends on Filters once the page's resetView removes the Reset button", async () => {
    const user = userEvent.setup();
    render(<PageResetHarness />);

    await user.click(reset());

    expect(await screen.findByRole("textbox", { name: "common:tableList.search.label" })).toHaveValue("");
    expect(screen.queryByRole("button", { name: "common:tableList.actions.resetToDefaults" })).not.toBeInTheDocument();
    expect(filtersButton()).toHaveFocus();
  });
});
