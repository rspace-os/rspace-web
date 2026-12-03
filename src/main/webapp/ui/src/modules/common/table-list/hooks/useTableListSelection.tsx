import type { Namespace } from "i18next";
import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Checkbox } from "@/modules/common/ui/checkbox";
import type { TableListSelection } from "../types";

/** The select-all-page checkbox, the per-row checkboxes and the selected-row test for a table list's page of rows. */
export function useTableListSelection<TDocument>(
  selection: TableListSelection<TDocument> | undefined,
  visibleRowIds: readonly string[],
): {
  selectAllControl: ReactNode | undefined;
  renderRowSelection: (rowId: string, row: TDocument) => ReactNode | undefined;
  isSelected: (rowId: string) => boolean;
} {
  const { t } = useTranslation<Namespace>("common");
  if (!selection) {
    return { selectAllControl: undefined, renderRowSelection: () => undefined, isSelected: () => false };
  }

  const setSelected = (ids: readonly string[], checked: boolean) => {
    const next = new Set(selection.value);
    ids.forEach((rowId) => {
      if (checked) next.add(rowId);
      else next.delete(rowId);
    });
    selection.onChange(next);
  };

  const selectedVisibleCount = visibleRowIds.filter((rowId) => selection.value.has(rowId)).length;
  const allVisibleSelected = visibleRowIds.length > 0 && selectedVisibleCount === visibleRowIds.length;
  const someVisibleSelected = selectedVisibleCount > 0 && !allVisibleSelected;
  const missingVisibleCount = visibleRowIds.length - selectedVisibleCount;
  const headerSelectionDisabled =
    selection.disabled === true ||
    visibleRowIds.length === 0 ||
    (!allVisibleSelected && selection.value.size + missingVisibleCount > selection.maximumCount);

  return {
    selectAllControl: (
      <Checkbox
        aria-label={t("tableList.selection.selectAllPage")}
        checked={allVisibleSelected}
        indeterminate={someVisibleSelected}
        disabled={headerSelectionDisabled}
        onCheckedChange={(checked) => setSelected(visibleRowIds, checked)}
      />
    ),
    renderRowSelection: (rowId, row) => (
      <Checkbox
        aria-label={t("tableList.selection.selectRow", {
          row: selection.getRowLabel?.(row) ?? rowId,
        })}
        checked={selection.value.has(rowId)}
        disabled={selection.disabled || (!selection.value.has(rowId) && selection.value.size >= selection.maximumCount)}
        onCheckedChange={(checked) => setSelected([rowId], checked)}
      />
    ),
    isSelected: (rowId) => selection.value.has(rowId),
  };
}
