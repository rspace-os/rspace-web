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
    ["filters", /^common:tableList\.filters\.applied$/, "common:tableList.actions.closeFilters"],
    ["sorting", /^common:tableList\.sorting\.applied$/, "common:tableList.actions.closeSorting"],
    ["columns", /^common:tableList\.columns\.customised$/, "common:tableList.actions.closeColumns"],
  ])("returns focus to the %s button when its panel's close button closes it", async (_panel, trigger, close) => {
    const user = userEvent.setup();
    render(<Harness />);
    const button = screen.getByRole("button", { name: trigger });

    await user.click(button);
    await user.click(screen.getByRole("button", { name: close }));

    expect(button).toHaveAttribute("aria-expanded", "false");
    expect(button).toHaveFocus();
  });

  it("returns focus to the Filters button when Apply closes the filter panel", async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.click(filtersButton());
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));

    expect(screen.queryByRole("button", { name: "common:tableList.actions.closeFilters" })).not.toBeInTheDocument();
    expect(filtersButton()).toHaveFocus();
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
