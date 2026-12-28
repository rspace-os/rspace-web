import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import { formatDateTime } from "@/modules/common/i18n/localeFormat";
import commonEnglish from "@/modules/common/i18n/locales/en-US/common.json";
import { TableList } from "../TableList";
import { config, records } from "./fixtures/tableList";

describe("TableList card view", () => {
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
});
