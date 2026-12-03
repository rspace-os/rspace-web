import { FlexRender } from "@tanstack/react-table";
import type { Namespace } from "i18next";
import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { valueBehaviourOf } from "../fieldValueBehaviour";
import type { useTableListTable } from "../hooks/useTableListTable";
import type { TableListPresentationVisibility, TableListProps } from "../types";
import { displayValue } from "../utils/displayValue";
import { selectionColumnId } from "../utils/features";
import { type BodyState, presentationClass } from "../utils/presentation";
import type { TableListCardItem } from "./TableListCard";
import { TableListCardGrid } from "./TableListCardGrid";

type TableListRow<TDocument extends Record<string, unknown>> = ReturnType<
  typeof useTableListTable<TDocument>
>["rowModel"]["rows"][number];

function toCardItem<TDocument extends Record<string, unknown>>(
  row: TableListRow<TDocument>,
  {
    config,
    titleFormat,
    locale,
    renderRowSelection,
    selected,
  }: {
    config: TableListProps<TDocument>["config"];
    titleFormat: ReturnType<typeof valueBehaviourOf>["displayFormat"];
    locale: Parameters<typeof displayValue>[1];
    renderRowSelection: (rowId: string, row: TDocument) => ReactNode;
    selected: boolean | undefined;
  },
): TableListCardItem {
  const cells = row.getVisibleCells();
  const titleCell = row.getAllCells().find((cell) => cell.column.id === config.useAsTitle);
  const footerCells = cells.filter((cell) => cell.column.columnDef.meta?.item?.placement === "footer");
  const fields = cells
    .filter(
      (cell) =>
        cell.column.id !== selectionColumnId &&
        cell.column.id !== config.useAsTitle &&
        cell.column.columnDef.meta?.item?.placement !== "footer",
    )
    .map((cell) => ({
      id: cell.column.id,
      label: cell.column.columnDef.meta?.item?.label ?? cell.column.id,
      value: <FlexRender cell={cell} />,
      fullWidth: cell.column.columnDef.meta?.item?.fullWidth,
    }));

  return {
    id: row.id,
    title: titleCell ? (
      <FlexRender cell={titleCell} />
    ) : (
      displayValue(row.original[config.useAsTitle], locale, titleFormat)
    ),
    fields,
    selection: renderRowSelection(row.id, row.original),
    actions: footerCells.length > 0 ? footerCells.map((cell) => <FlexRender key={cell.id} cell={cell} />) : undefined,
    selected,
  };
}

/** The card presentation of a table list: one card per document. */
export function TableListCardView<TDocument extends Record<string, unknown>>({
  config,
  rowModel,
  presentation,
  label,
  refreshing,
  bodyState,
  notice,
  reserveEmptyRows,
  selectAllControl,
  renderRowSelection,
  isSelected,
}: {
  config: TableListProps<TDocument>["config"];
  rowModel: ReturnType<typeof useTableListTable<TDocument>>["rowModel"];
  presentation: Exclude<TableListPresentationVisibility, false>;
  label: string;
  refreshing: boolean;
  bodyState: BodyState;
  notice: ReactNode;
  reserveEmptyRows: boolean;
  selectAllControl: ReactNode | undefined;
  renderRowSelection: (rowId: string, row: TDocument) => ReactNode;
  isSelected: (rowId: string) => boolean;
}) {
  const { i18n, t } = useTranslation<Namespace>("common");

  const body = (): ReactNode => {
    switch (bodyState) {
      case "loading":
        return (
          <section aria-label={label} aria-busy="true" data-slot="table-list-card-view" className="py-3">
            <div aria-hidden="true" className="grid grid-cols-1 gap-3 @3xl/table-list:grid-cols-2">
              {Array.from({ length: 4 }, (_, index) => (
                <Skeleton key={index} className="h-28 w-full rounded-md" />
              ))}
            </div>
          </section>
        );
      case "rows": {
        const titleField = config.fields.find((field) => field.name === config.useAsTitle);
        const titleFormat = valueBehaviourOf(titleField, { idField: config.idField }).displayFormat;
        const locale = { language: i18n.resolvedLanguage ?? i18n.language, yes: t("actions.yes"), no: t("actions.no") };
        return (
          <TableListCardGrid
            label={label}
            items={rowModel.rows.map((row) =>
              toCardItem(row, {
                config,
                titleFormat,
                locale,
                renderRowSelection,
                selected: selectAllControl === undefined ? undefined : isSelected(row.id),
              }),
            )}
            busy={refreshing}
            selectionControl={
              selectAllControl === undefined ? undefined : (
                <>
                  {selectAllControl}
                  <span aria-hidden="true">{t("tableList.selection.selectAllPage")}</span>
                </>
              )
            }
          />
        );
      }
      case "error":
      case "empty":
        return (
          <section aria-label={label} className={reserveEmptyRows ? "min-h-90 py-3" : "min-h-40 py-3"}>
            {notice}
          </section>
        );
    }
  };

  return <div className={presentationClass(presentation)}>{body()}</div>;
}
