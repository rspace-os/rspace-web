import type { Ref } from "react";
import { useTranslation } from "react-i18next";
import type { AlertEntry } from "@/modules/common/stores/tableListAlertsStore";
import { useTableListAlertsStore } from "@/modules/common/stores/tableListAlertsStore";
import { TableListAlertItem } from "./TableListAlertItem";

const noAlerts: readonly AlertEntry[] = [];

/**
 * The live region stays mounted so an alert pushed into it is announced. Only the table its store is attached to
 * shows the alerts, so the region is empty when the table first commits.
 */
export function TableListAlertStack({
  instanceId,
  onPresented,
  ref,
}: {
  instanceId: string;
  onPresented: (renderKey: number) => void;
  ref: Ref<HTMLDivElement>;
}) {
  const { t } = useTranslation("common");
  const entries = useTableListAlertsStore((state) => state.entries);
  const attached = useTableListAlertsStore((state) => state.attachedTo === instanceId);
  const undo = useTableListAlertsStore((state) => state.undo);
  const dismiss = useTableListAlertsStore((state) => state.dismiss);
  const alerts = attached ? entries : noAlerts;
  return (
    // A plain polite live region: announces added alerts without claiming the page's single "status" role.
    <div ref={ref} aria-live="polite" aria-relevant="additions text">
      {alerts.length > 0 ? (
        <ul aria-label={t("tableList.alerts.label")} className="mb-3 space-y-2 pt-3">
          {alerts.map((alert) => (
            <TableListAlertItem
              key={alert.renderKey}
              alert={alert}
              onUndo={undo}
              onDismiss={dismiss}
              onPresented={onPresented}
            />
          ))}
        </ul>
      ) : null}
    </div>
  );
}
