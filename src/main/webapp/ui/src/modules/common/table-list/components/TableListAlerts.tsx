import { useTranslation } from "react-i18next";
import { useShallow } from "zustand/react/shallow";
import type { AlertEntry } from "@/modules/common/stores/tableListAlertsStore";
import { useTableListAlertsStore } from "@/modules/common/stores/tableListAlertsStore";
import { TableListAlertItem } from "./TableListAlertItem";

const noAlerts: readonly AlertEntry[] = [];

/**
 * The live region stays mounted so an alert pushed into it is announced. Only the table its store is attached to
 * shows the alerts, so the region is empty when the table first commits.
 */
export function TableListAlertStack({ instanceId }: { instanceId: string }) {
  const { t } = useTranslation("common");
  const { alerts, undo, dismiss } = useTableListAlertsStore(
    useShallow((state) => ({
      alerts: state.attachedTo === instanceId ? state.entries : noAlerts,
      undo: state.undo,
      dismiss: state.dismiss,
    })),
  );
  return (
    // A plain polite live region: announces added alerts without claiming the page's single "status" role.
    <div aria-live="polite" aria-relevant="additions text">
      {alerts.length > 0 ? (
        <ul aria-label={t("tableList.alerts.label")} className="mb-3 space-y-2 pt-3">
          {alerts.map((alert) => (
            <TableListAlertItem key={alert.renderKey} alert={alert} onUndo={undo} onDismiss={dismiss} />
          ))}
        </ul>
      ) : null}
    </div>
  );
}
