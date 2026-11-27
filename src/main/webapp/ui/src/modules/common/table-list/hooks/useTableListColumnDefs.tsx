import { Temporal } from "@js-temporal/polyfill";
import { type ColumnDef, constructSortFn, createColumnHelper } from "@tanstack/react-table";
import { isPlainObject } from "es-toolkit";
import type { Namespace } from "i18next";
import { type ReactNode, useMemo } from "react";
import { useTranslation } from "react-i18next";
import type { FieldListConfig, FieldValueSource, ResolvedFieldConfig } from "@/modules/common/collection/config";
import { useFieldLabels } from "@/modules/common/collection/useFieldLabels";
import { parseInstant } from "@/modules/common/time/instant";
import { valueBehaviourOf } from "../fieldValueBehaviour";
import type { TableListProps, TableListUiColumn } from "../types";
import { displayValue } from "../utils/displayValue";
import { type ColumnMeta, selectionColumnId, type tableListFeatures } from "../utils/features";

/** The raw value a derived column reads from its relationship target or runtime-field response. */
function sourceValue<TDocument extends Record<string, unknown>>(
  row: TDocument,
  source: FieldValueSource<TDocument>,
): unknown {
  const holder = source.kind === "relationshipTarget" ? row[source.owner] : row[source.responseField];
  if (!isPlainObject(holder)) return undefined;
  if (source.kind === "runtimeField") return holder[source.id];
  const target: unknown = holder.value;
  return isPlainObject(target) ? target[source.targetField] : undefined;
}

/**
 * Orders date-time values chronologically; `Temporal.Instant` throws when compared with `<`. A missing or
 * unreadable value sorts before every instant.
 */
const sortInstants = constructSortFn({
  resolveDataValue: (value: unknown) =>
    value instanceof Temporal.Instant ? value : typeof value === "string" ? parseInstant(value) : null,
  sort: (a: Temporal.Instant | null, b: Temporal.Instant | null) =>
    a === null || b === null ? Number(b === null) - Number(a === null) : Temporal.Instant.compare(a, b),
});

function fieldMeta<TDocument>(
  field: ResolvedFieldConfig<TDocument>,
  list: FieldListConfig<TDocument> | undefined,
  label: string,
): ColumnMeta {
  return {
    labelKey: field.labelKey,
    label: field.label,
    derivedLabel: field.derivedLabel,
    origin: field.origin,
    item: { ...list?.item, label },
    widthMode: list?.widthMode,
    descriptionKey: list?.descriptionKey,
    description: list?.description,
  };
}

function uiMeta<TDocument>(column: TableListUiColumn<TDocument>): ColumnMeta {
  return {
    label: typeof column.label === "string" ? column.label : column.id,
    item: { ...column.item, label: column.label },
    widthMode: column.widthMode,
  };
}

function TitleButton({ onClick, children }: { onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      className="font-medium text-link hover:underline focus-visible:rounded-sm focus-visible:ring-2 focus-visible:ring-ring"
      onClick={onClick}
    >
      {children}
    </button>
  );
}

/** The table's column definitions: an optional selection column, the listed fields, then the UI columns. */
export function useTableListColumnDefs<TDocument extends Record<string, unknown>>({
  config,
  listFields,
  hasSelection,
  onRowOpen,
  sortingEnabled,
  uiColumns,
}: {
  config: TableListProps<TDocument>["config"];
  listFields: readonly ResolvedFieldConfig<TDocument>[];
  hasSelection: boolean;
  onRowOpen: TableListProps<TDocument>["onRowOpen"];
  sortingEnabled: boolean;
  uiColumns: readonly TableListUiColumn<TDocument>[];
}): readonly ColumnDef<typeof tableListFeatures, TDocument, unknown>[] {
  const { i18n, t } = useTranslation<Namespace>("common");
  const language = i18n.resolvedLanguage ?? i18n.language;
  const { fieldLabel } = useFieldLabels();
  return useMemo(() => {
    const columnHelper = createColumnHelper<typeof tableListFeatures, TDocument>();
    const locale = { language, yes: t("actions.yes"), no: t("actions.no") };

    const selectionColumn = columnHelper.display({
      id: selectionColumnId,
      header: () => null,
      cell: () => null,
      size: 28,
      minSize: 28,
      maxSize: 28,
      enableSorting: false,
      enableResizing: false,
    });

    const fieldColumn = (field: ResolvedFieldConfig<TDocument>) => {
      const list = field.list || undefined;
      const label = fieldLabel(field);
      const { behaviour, displayFormat } = valueBehaviourOf(field, { idField: config.idField });
      const isTitle = field.name === config.useAsTitle;
      return columnHelper.accessor(
        // Derived columns return their shown value so client-side sorting orders by it, not by the owner object.
        (row): unknown => (list?.valueSource ? sourceValue(row, list.valueSource) : row[field.name]),
        {
          id: field.name,
          header: () => (list?.renderHeader ? list.renderHeader({ config, field }) : label),
          cell: ({ row, getValue }) => {
            const content = list?.renderCell
              ? list.renderCell({ config, field, row: row.original, value: row.original[field.name] })
              : displayValue(getValue(), locale, displayFormat);
            if (!isTitle || !onRowOpen) return content;
            return <TitleButton onClick={() => onRowOpen(row.original)}>{content}</TitleButton>;
          },
          meta: fieldMeta(field, list, label),
          size: list?.width,
          minSize: list?.minWidth,
          maxSize: list?.maxWidth,
          enableSorting: sortingEnabled && field.capabilities.sortable,
          // `sortUndefined: false` hands omitted values to sortInstants too, so they sort with null ones.
          ...(behaviour.comparesAsInstant ? { sortFn: sortInstants, sortUndefined: false } : {}),
        },
      );
    };

    const uiColumn = (column: TableListUiColumn<TDocument>) =>
      columnHelper.display({
        id: column.id,
        header: () => column.label,
        cell: ({ row }) => column.renderCell(row.original, row.id),
        size: column.width,
        minSize: column.minWidth,
        maxSize: column.maxWidth,
        enableSorting: false,
        meta: uiMeta(column),
      });

    return columnHelper.columns([
      ...(hasSelection ? [selectionColumn] : []),
      ...listFields.map(fieldColumn),
      ...uiColumns.map(uiColumn),
    ]);
  }, [language, t, config, hasSelection, listFields, onRowOpen, sortingEnabled, uiColumns, fieldLabel]);
}
