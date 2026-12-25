import { createContext, type ReactNode, useContext, useMemo, useState } from "react";
import { useStore } from "zustand";
import { devtools } from "zustand/middleware";
import { createStore } from "zustand/vanilla";
import type { TableListAlert, TableListAlertsApi } from "@/modules/common/table-list/types";

export type AlertEntry = TableListAlert & {
  /** Unique per push, so a replacement mounts a new item. */
  renderKey: number;
  status: "idle" | "undoing" | "failed";
  failure?: string;
};

/** The focus work of the table that shows a store's alerts. The store calls it but never touches the DOM itself. */
export type TableListAlertsView = {
  /** Names the table in the error for two tables sharing one store. */
  readonly label: string;
  /** Removes the alert by running `commit`, moving focus when the dismissal came from inside the alert. */
  dismiss: (id: string, commit: () => void) => void;
  /** Applies `change` at once, so the focus work after it sees the new DOM, then focuses the failed alert. */
  undoFailed: (entry: AlertEntry, change: () => void) => void;
  /** Applies `change` at once, then focuses the restored row or the fallback control. */
  undone: (entry: AlertEntry, change: () => void) => void;
};

export type TableListAlertsState = {
  /** Newest first. */
  entries: readonly AlertEntry[];
  /** The instance id of the table showing the alerts. */
  attachedTo: string | null;
  /**
   * Records the given keys of live entries as shown by the attached table, which a table that takes the store later
   * drops. Returns the keys newly recorded.
   */
  markPresented: (renderKeys: readonly number[]) => number[];
  /** Returns false, after reporting the clash, when another table already shows this store's alerts. */
  attach: (instanceId: string, view: TableListAlertsView) => boolean;
  detach: (instanceId: string, view: TableListAlertsView) => void;
  push: TableListAlertsApi["push"];
  dismiss: TableListAlertsApi["dismiss"];
  undo: (id: string) => Promise<void>;
};

// Alerts hold React nodes and callbacks, which the DevTools extension cannot serialise.
const hiddenFromDevtools = new Set(["message", "actions", "icon", "undo"]);

/** The message for a failed undo; an alert's own `describeError` that throws falls back to the default message. */
function describeFailure(undo: NonNullable<AlertEntry["undo"]>, error: unknown): string | undefined {
  try {
    return undo.describeError?.(error);
  } catch {
    return undefined;
  }
}

export function createTableListAlertsStore() {
  let nextRenderKey = 0;
  let view: TableListAlertsView | null = null;
  let lastAttachedTo: string | null = null;
  // Render keys of the entries the attached table has shown; never larger than the live entries.
  const presented = new Set<number>();
  return createStore<TableListAlertsState>()(
    devtools(
      (set, get) => {
        const write = (entries: readonly AlertEntry[], action: string, extra?: Partial<TableListAlertsState>) => {
          const live = new Set(entries.map(({ renderKey }) => renderKey));
          for (const key of presented) if (!live.has(key)) presented.delete(key);
          set({ ...extra, entries }, false, action);
        };
        const remove = (id: string) =>
          write(
            get().entries.filter((entry) => entry.id !== id),
            "remove",
          );
        const update = (id: string, change: Partial<Pick<AlertEntry, "status" | "failure">>) =>
          write(
            get().entries.map((entry) => (entry.id === id ? { ...entry, ...change } : entry)),
            "update",
          );
        return {
          entries: [],
          attachedTo: null,
          markPresented: (renderKeys) => {
            const live = new Set(get().entries.map(({ renderKey }) => renderKey));
            const batch = renderKeys.filter((key) => live.has(key) && !presented.has(key));
            for (const key of batch) presented.add(key);
            return batch;
          },
          attach: (instanceId, next) => {
            if (view && get().attachedTo !== instanceId) {
              console.error(
                `TableList ${next.label} was given the alerts store that TableList ${view.label} already shows, so it ` +
                  "shows no alerts. Give each table its own store.",
              );
              return false;
            }
            // A different table drops what the previous one showed; alerts it never showed carry over.
            const switched = lastAttachedTo !== null && lastAttachedTo !== instanceId;
            lastAttachedTo = instanceId;
            view = next;
            const { entries } = get();
            const kept = switched ? entries.filter(({ renderKey }) => !presented.has(renderKey)) : entries;
            if (switched) presented.clear();
            write(kept, "attach", { attachedTo: instanceId });
            return true;
          },
          detach: (instanceId, leaving) => {
            if (get().attachedTo !== instanceId || view !== leaving) return;
            view = null;
            set({ attachedTo: null }, false, "detach");
          },
          push: (...alerts) => {
            if (alerts.length === 0) return;
            const ids = new Set(alerts.map(({ id }) => id));
            const added = alerts.map((alert): AlertEntry => ({ ...alert, renderKey: ++nextRenderKey, status: "idle" }));
            write([...added.toReversed(), ...get().entries.filter(({ id }) => !ids.has(id))], "push");
          },
          dismiss: (id) => {
            if (view) view.dismiss(id, () => remove(id));
            else remove(id);
          },
          undo: async (id) => {
            const entry = get().entries.find((candidate) => candidate.id === id);
            if (!entry?.undo || entry.status === "undoing") return;
            const { renderKey, undo } = entry;
            // The table, not its view: a re-attach by the same table replaces the view but keeps the focus work there.
            const origin = get().attachedTo;
            update(id, { status: "undoing" });
            let failed: { failure: string | undefined } | null = null;
            try {
              await undo.run();
            } catch (error) {
              failed = { failure: describeFailure(undo, error) };
            }
            // A replaced or dismissed alert keeps its replacement; a detached table takes no focus.
            if (!get().entries.some((candidate) => candidate.renderKey === renderKey)) return;
            const live = origin !== null && origin === get().attachedTo ? view : null;
            if (failed) {
              const { failure } = failed;
              const change = () => update(id, { status: "failed", failure });
              if (live) live.undoFailed(entry, change);
              else change();
              return;
            }
            const change = () => remove(id);
            if (live) live.undone(entry, change);
            else change();
          },
        };
      },
      {
        name: "TableListAlerts",
        enabled: import.meta.env.DEV,
        serialize: { replacer: (key: string, value: unknown) => (hiddenFromDevtools.has(key) ? undefined : value) },
      },
    ),
  );
}

export type TableListAlertsStore = ReturnType<typeof createTableListAlertsStore>;

/** A store for a page that pushes alerts into a table it renders; pass it to that table as `alertsStore`. */
export function useCreateTableListAlertsStore(): TableListAlertsStore {
  // Never disconnected from DevTools: StrictMode's extra cleanup would disconnect a store that lives on. The
  // connection exists only in development with the extension installed, so leaking one per store is accepted.
  const [store] = useState(createTableListAlertsStore);
  return store;
}

const TableListAlertsStoreContext = createContext<TableListAlertsStore | null>(null);

export function TableListAlertsStoreProvider({
  store,
  children,
}: {
  store: TableListAlertsStore;
  children: ReactNode;
}) {
  return <TableListAlertsStoreContext value={store}>{children}</TableListAlertsStoreContext>;
}

export function useTableListAlertsStore<T>(selector: (state: TableListAlertsState) => T): T {
  const store = useContext(TableListAlertsStoreContext);
  if (!store) throw new Error("useTableListAlertsStore must be used inside a TableList");
  return useStore(store, selector);
}

/** Pushes and dismisses the enclosing table's alerts; the returned functions are stable. */
export function useTableListAlerts(): TableListAlertsApi {
  const store = useContext(TableListAlertsStoreContext);
  if (!store) throw new Error("useTableListAlerts must be used inside a TableList");
  return useMemo(() => {
    const { push, dismiss } = store.getState();
    return { push, dismiss };
  }, [store]);
}
