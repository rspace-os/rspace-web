import { TableListLayout } from "./components/TableListLayout";
import type { TableListProps } from "./types";

export { useTableListAlerts } from "@/modules/common/stores/tableListAlertsStore";
export type { TableListAlert } from "./alertTypes";
export { TableListAlertItem } from "./components/TableListAlertItem";
export type {
  TableListFilterButtons,
  TableListPresentations,
  TableListPresentationVisibility,
  TableListProps,
  TableListRowActions,
  TableListRuntimeFields,
  TableListSelection,
  TableListSelectionContext,
} from "./types";

export function TableList<TDocument extends Record<string, unknown>>(props: TableListProps<TDocument>) {
  return <TableListLayout {...props} />;
}
