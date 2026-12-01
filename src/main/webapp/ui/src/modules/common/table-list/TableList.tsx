import { TableListLayout } from "./components/TableListLayout";
import type { TableListProps } from "./types";

export { useTableListAlerts } from "@/modules/common/stores/tableListAlertsStore";
export { TableListAlertItem } from "./components/TableListAlertItem";
export type {
  TableListAlert,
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
