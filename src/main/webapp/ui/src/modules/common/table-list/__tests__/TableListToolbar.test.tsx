import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { TableListToolbar } from "../components/TableListToolbar";
import { config } from "./fixtures/tableList";

function renderToolbar(calls: string[]) {
  render(
    <TableListToolbar
      config={config}
      collectionLabel="Records"
      features={{
        filtering: { value: { search: "microscope", expression: null }, onChange: () => calls.push("filtering") },
        sorting: false,
        pagination: false,
        columns: false,
      }}
      activePanel={null}
      controlPanelId="panel"
      filterCount={0}
      onPanelChange={() => undefined}
      onAfterReset={() => calls.push("after")}
      focusAfterReset={() => calls.push("focus")}
    />,
  );
  return screen.getByRole("button", { name: "common:tableList.actions.resetToDefaults" });
}

describe("TableListToolbar reset", () => {
  it("runs onAfterReset, then moves focus, after the built-in reset", async () => {
    const user = userEvent.setup();
    const calls: string[] = [];
    const reset = renderToolbar(calls);

    await user.click(reset);

    expect(calls).toEqual(["filtering", "after", "focus"]);
  });
});
