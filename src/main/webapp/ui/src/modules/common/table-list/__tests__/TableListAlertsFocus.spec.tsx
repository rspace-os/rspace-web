import "@/modules/common/styles/index.css";
import { cleanup, render } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { createTableListAlertsStore } from "@/modules/common/stores/tableListAlertsStore";
import { TableList } from "../TableList";
import { config, records } from "./fixtures/tableList";

afterEach(() => cleanup());

test("returns focus after an undo to the restored row's control in the presentation that is shown", async () => {
  const store = createTableListAlertsStore();
  render(
    <div style={{ width: 520 }}>
      <TableList
        alertsStore={store}
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        presentations={{ table: "wide", cards: "narrow" }}
        features={{ filtering: false, sorting: false, pagination: false, columns: false }}
        rowActions={{
          id: "actions",
          label: "Actions",
          renderCell: ({ row }) => (
            <button
              type="button"
              onClick={() =>
                store.getState().push({
                  id: `changed-${row.id}`,
                  message: `Changed ${row.title}.`,
                  undo: { run: async () => undefined, focusRowId: row.id },
                })
              }
            >
              {`Change ${row.title}`}
            </button>
          ),
          renderInteraction: () => null,
        }}
      />
    </div>,
  );
  const change = page.getByRole("button", { includeHidden: true }).filter({ hasText: /^Change Beta$/ });
  expect(change.elements()).toHaveLength(2);
  const shown = change.nth(1).element();
  await expect.element(change.nth(1)).toBeVisible();
  await expect.element(change.nth(0)).not.toBeVisible();

  await userEvent.click(change.nth(1));
  await userEvent.click(page.getByRole("button", { name: "Undo" }));

  await expect.element(page.elementLocator(shown)).toHaveFocus();
});
