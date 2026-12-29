import {
  type ColumnOrderState,
  type ColumnVisibilityState,
  functionalUpdate,
  type SortingState,
  useTable,
} from "@tanstack/react-table";
import type { Namespace } from "i18next";
import { useMemo } from "react";
import { useTranslation } from "react-i18next";
import type { FieldName } from "@/modules/common/collection/config";
import type { FilterState, TableListFeatures, TableListProps, TableListUiColumn } from "../types";
import { matchesFilters } from "../utils/clientFilters";
import { selectionColumnId, tableListFeatures, toFirstPage } from "../utils/features";
import { useTableListColumnDefs } from "./useTableListColumnDefs";
import { useTableListColumnSizing } from "./useTableListColumnSizing";

function featureValue<TValue>(feature: false | { value: TValue }): false | TValue {
  return feature === false ? false : feature.value;
}

/** The TanStack table for a table list: maps the list's features onto table state. */
export function useTableListTable<TDocument extends Record<string, unknown>>({
  config,
  rows,
  getRowId,
  features,
  clientSide,
  hasSelection,
  onRowOpen,
  uiColumns,
}: {
  config: TableListProps<TDocument>["config"];
  rows: readonly TDocument[];
  getRowId: TableListProps<TDocument>["getRowId"];
  features: TableListFeatures<TDocument>;
  clientSide: boolean;
  hasSelection: boolean;
  onRowOpen: TableListProps<TDocument>["onRowOpen"];
  uiColumns: readonly TableListUiColumn<TDocument>[];
}) {
  const { i18n } = useTranslation<Namespace>("common");
  const sortingFeature = features.sorting;
  const listFields = useMemo(() => config.fields.filter((field) => field.list !== false), [config.fields]);
  const visibleFields = features.columns === false ? config.defaultColumns : features.columns.value;
  const visibleSet = useMemo(() => new Set(visibleFields), [visibleFields]);
  const filteringState = featureValue(features.filtering);
  const sortingState = featureValue(sortingFeature);
  const paginationState = featureValue(features.pagination);

  const columns = useTableListColumnDefs({
    config,
    listFields,
    hasSelection,
    onRowOpen,
    sortingEnabled: sortingState !== false,
    uiColumns,
  });

  const sorting: SortingState = useMemo(
    () =>
      sortingState === false ? [] : sortingState.map((rule) => ({ id: rule.field, desc: rule.direction === "desc" })),
    [sortingState],
  );
  const columnOrder: ColumnOrderState = useMemo(
    () => [
      ...(hasSelection ? [selectionColumnId] : []),
      ...visibleFields,
      ...listFields.map((field) => field.name).filter((field) => !visibleSet.has(field)),
    ],
    [hasSelection, listFields, visibleFields, visibleSet],
  );
  const columnVisibility: ColumnVisibilityState = useMemo(
    () => Object.fromEntries(listFields.map((field) => [field.name, visibleSet.has(field.name)])),
    [listFields, visibleSet],
  );
  const pagination = useMemo(
    () => (paginationState === false ? { pageIndex: 0, pageSize: rows.length || 1 } : paginationState),
    [paginationState, rows.length],
  );
  const globalFilter = filteringState === false ? undefined : filteringState;
  const sizing = useTableListColumnSizing({ columns, columnOrder, columnVisibility });

  const table = useTable(
    {
      features: tableListFeatures,
      columns,
      data: rows,
      getRowId,
      state: {
        sorting,
        columnOrder,
        columnVisibility,
        pagination,
        globalFilter,
        columnSizing: sizing.columnSizing,
      },
      globalFilterFn: (row, _columnId, value: FilterState<TDocument>) =>
        matchesFilters(row.original, config, value, i18n.resolvedLanguage ?? i18n.language),
      getColumnCanGlobalFilter: (column) => column.id === listFields[0]?.name,
      manualFiltering: !clientSide,
      manualSorting: !clientSide,
      manualPagination: !clientSide,
      rowCount: features.pagination === false ? rows.length : features.pagination.rowCount,
      enableMultiSort: true,
      columnResizeMode: "onEnd",
      onColumnSizingChange: sizing.onColumnSizingChange,
      onSortingChange:
        sortingFeature === false
          ? undefined
          : (updater) => {
              const next = functionalUpdate(updater, sorting).map((rule) => ({
                field: rule.id as FieldName<TDocument>,
                direction: rule.desc ? ("desc" as const) : ("asc" as const),
              }));
              sortingFeature.onChange(next);
              toFirstPage(features.pagination);
            },
    },
    // The header subscribes to column resizing itself, so a drag re-renders only the header row.
    (state) => ({ columnSizing: state.columnSizing }),
  );

  const rowModel = table.getRowModel();
  const { visibleRows, visibleRowIds } = useMemo(
    () => ({
      visibleRows: rowModel.rows.map((row) => row.original),
      visibleRowIds: rowModel.rows.map((row) => row.id),
    }),
    [rowModel],
  );

  return { table, rowModel, visibleRows, visibleRowIds, sizing };
}
