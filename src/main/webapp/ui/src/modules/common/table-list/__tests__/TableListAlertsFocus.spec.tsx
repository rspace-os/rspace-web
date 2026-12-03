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
  const [hidden, shown] = [...document.querySelectorAll("button")].filter(
    (button) => button.textContent === "Change Beta",
  );
  expect(hidden.compareDocumentPosition(shown) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  const shownChange = page.elementLocator(shown);
  await expect.element(shownChange).toBeVisible();
  await expect.element(page.elementLocator(hidden)).not.toBeVisible();

  await userEvent.click(shownChange);
  await userEvent.click(page.getByRole("button", { name: "Undo" }));

  await expect.element(shownChange).toHaveFocus();
});
