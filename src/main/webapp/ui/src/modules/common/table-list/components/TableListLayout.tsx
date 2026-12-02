import { onlineManager } from "@tanstack/react-query";
import type { Namespace } from "i18next";
import { use, useCallback, useId, useState, useSyncExternalStore } from "react";
import { useTranslation } from "react-i18next";
import { collectionText } from "@/modules/common/collection/config";
import {
  TableListAlertsStoreProvider,
  useCreateTableListAlertsStore,
} from "@/modules/common/stores/tableListAlertsStore";
import { TooltipProvider } from "@/modules/common/ui/tooltip";
import { cn } from "@/modules/common/utils/cn";
import { useRowActionColumn } from "../hooks/useRowActionColumn";
import { TableListFocusContext, useTableListFocus } from "../hooks/useTableListFocus";
import { TableListPageRegistryContext } from "../TableListPageRegistry";
import type { TableListProps } from "../types";
import { visibleFilterCount } from "../utils/filterDrafts";
import { RestoredViewIssue } from "./RestoredViewIssue";
import { TableListAlertStack } from "./TableListAlerts";
import { TableListControlPanel } from "./TableListControlPanel";
import { TableListDataTable } from "./TableListDataTable";
import { TableListHeader } from "./TableListHeader";
import { type TableListControlPanel as ControlPanel, TableListToolbar } from "./TableListToolbar";

const subscribeOnline = (onChange: () => void) => onlineManager.subscribe(onChange);

const getOnline = () => onlineManager.isOnline();

/** Restyles shared components rendered inside the table to its compact look. */
const childOverrides = [
  // Item rows carry their own padding; inside a table cell they sit flush.
  "[&_[data-inventory-item]]:p-0",
  // Small corners on badges, buttons and inputs, even where a caller rounds them more.
  "[&_[data-slot=badge]]:rounded-sm",
  "[&_[data-slot=button]]:rounded-sm",
  "[&_[data-slot=input]]:rounded-sm",
  // Compact icons throughout; `!` beats the size classes components put on their own icons.
  "[&_svg]:size-3.5!",
].join(" ");

export function TableListLayout<TDocument extends Record<string, unknown>>({
  config,
  rows,
  getRowId,
  features,
  clientSide,
  status = "idle",
  error,
  onRowOpen,
  createAction,
  headingClassName,
  uiColumns,
  rowActions,
  selection,
  filterButtons,
  hideFilterPanel,
  debounceSearch,
  presentations,
  renderRows,
  renderRowsWhenEmpty,
  emptyDescription,
  variant = "card",
  hideHeader = false,
  reserveEmptyRows,
  runtimeFields,
  authScope,
  restoredViewIssue,
  alertsStore,
  persistenceIdentity,
}: TableListProps<TDocument>) {
  const { t } = useTranslation<Namespace>("common");
  const keyText = collectionText(t);
  const online = useSyncExternalStore(subscribeOnline, getOnline, getOnline);
  const [activePanel, setActivePanel] = useState<ControlPanel | null>(null);
  const instanceId = useId();
  const controlPanelId = `${instanceId}-panel`;
  const ownStore = useCreateTableListAlertsStore();
  const alerts = alertsStore ?? ownStore;
  const registry = use(TableListPageRegistryContext);
  const slug = config.slug;
  const parameterPrefix = persistenceIdentity?.parameterPrefix;
  const storageKey = persistenceIdentity?.storageKey;
  const collectionLabel = keyText(config.labels.pluralKey);
  const { attach: attachFocus, registry: focusRegistry } = useTableListFocus(
    alerts,
    instanceId,
    `"${slug}" (${collectionLabel})`,
  );
  // Stable per identity: a new callback re-attaches the store, dropping a focus request an alert just made.
  const attachRoot = useCallback(
    (node: HTMLElement) => {
      const detach = attachFocus(node);
      const release =
        parameterPrefix === undefined || storageKey === undefined
          ? undefined
          : registry.register(instanceId, slug, [
              { kind: "parameterPrefix", value: parameterPrefix },
              { kind: "storageKey", value: storageKey },
            ]);
      return () => {
        release?.();
        detach();
      };
    },
    [attachFocus, instanceId, parameterPrefix, registry, slug, storageKey],
  );
  const filterCount = visibleFilterCount(features.filtering);
  const { uiColumns: tableUiColumns, interaction } = useRowActionColumn({ rowActions, uiColumns, rows, getRowId });
  return (
    <TooltipProvider delay={250}>
      <TableListAlertsStoreProvider store={alerts}>
        <section
          ref={attachRoot}
          data-table-list
          className={cn("text-foreground", childOverrides)}
        >
          {hideHeader ? null : (
            <div className={cn(variant === "card" && "mb-5")}>
              <TableListHeader
                config={config}
                collectionLabel={collectionLabel}
                createAction={createAction}
                headingClassName={headingClassName}
                divided={variant === "transparent"}
              />
            </div>
          )}
          <div className={cn(variant === "card" && "rounded-sm border bg-card px-3")}>
            <TableListFocusContext value={focusRegistry}>
              <TableListAlertStack instanceId={instanceId} />
            </TableListFocusContext>
            {clientSide === false && !online ? (
              <p role="status" className="py-3 text-sm text-muted-foreground">
                {t("tableList.offline")}
              </p>
            ) : null}
            {restoredViewIssue ? (
              <RestoredViewIssue issue={restoredViewIssue} />
            ) : (
              <>
                <TableListToolbar
                  config={config}
                  collectionLabel={collectionLabel}
                  features={features}
                  clientSide={clientSide}
                  activePanel={activePanel}
                  controlPanelId={controlPanelId}
                  filterCount={filterCount}
                  filterButtons={filterButtons}
                  hideFilterPanel={hideFilterPanel}
                  debounceSearch={debounceSearch}
                  onPanelChange={setActivePanel}
                  onAfterReset={() => setActivePanel(null)}
                />
                <TableListControlPanel
                  runtimeFields={runtimeFields}
                  authScope={authScope}
                  activePanel={activePanel}
                  controlPanelId={controlPanelId}
                  config={config}
                  features={features}
                  onClose={() => setActivePanel(null)}
                />
                <TableListDataTable
                  config={config}
                  rows={rows}
                  getRowId={getRowId}
                  features={features}
                  clientSide={clientSide}
                  status={status}
                  error={error}
                  onRowOpen={onRowOpen}
                  collectionLabel={collectionLabel}
                  reserveEmptyRows={reserveEmptyRows}
                  uiColumns={tableUiColumns}
                  selection={selection}
                  presentations={presentations}
                  renderRows={renderRows}
                  renderRowsWhenEmpty={renderRowsWhenEmpty}
                  emptyDescription={emptyDescription}
                />
              </>
            )}
          </div>
        </section>
        {interaction}
      </TableListAlertsStoreProvider>
    </TooltipProvider>
  );
}
