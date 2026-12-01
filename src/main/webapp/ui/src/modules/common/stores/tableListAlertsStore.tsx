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
  /** Whether the attached table has committed this entry; the newest unpresented entry may take focus. */
  presented: boolean;
};

/** The focus work of the table that shows a store's alerts. The store calls it but never touches the DOM itself. */
export type TableListAlertsView = {
  /** Names the table in the error for two tables sharing one store. */
  label: string;
  /** Called before a pushed entry is published, so the view can watch for it to appear. */
  armPush: (entry: AlertEntry) => void;
  /** Removes the alert by running `commit`, moving focus when the dismissal came from inside the alert. */
  dismiss: (id: string, commit: () => void) => void;
  /** Applies a change at once, so focus work after it sees the new DOM. */
  commit: (change: () => void) => void;
  undoFailed: (entry: AlertEntry) => void;
  undone: (entry: AlertEntry) => void;
};

export type TableListAlertsState = {
  /** Newest first. */
  entries: readonly AlertEntry[];
  /** The instance id of the table showing the alerts. */
  attachedTo: string | null;
  insert: (entries: readonly AlertEntry[]) => void;
  remove: (id: string) => void;
  update: (id: string, change: Partial<Pick<AlertEntry, "status" | "failure">>) => void;
  markPresented: (renderKeys: readonly number[]) => void;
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
  return createStore<TableListAlertsState>()(
    devtools(
      (set, get) => ({
        entries: [],
        attachedTo: null,
        insert: (entries) => {
          if (entries.length === 0) return;
          const ids = new Set(entries.map(({ id }) => id));
          set(
            (state) => ({ entries: [...entries.toReversed(), ...state.entries.filter(({ id }) => !ids.has(id))] }),
            false,
            "insert",
          );
        },
        remove: (id) =>
          set((state) => ({ entries: state.entries.filter((entry) => entry.id !== id) }), false, "remove"),
        update: (id, change) =>
          set(
            (state) => ({ entries: state.entries.map((entry) => (entry.id === id ? { ...entry, ...change } : entry)) }),
            false,
            "update",
          ),
        markPresented: (renderKeys) => {
          const keys = new Set(renderKeys);
          set(
            (state) => ({
              entries: state.entries.map((entry) =>
                keys.has(entry.renderKey) && !entry.presented ? { ...entry, presented: true } : entry,
              ),
            }),
            false,
            "markPresented",
          );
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
          set(
            (state) => ({
              attachedTo: instanceId,
              entries: switched ? state.entries.filter((entry) => !entry.presented) : state.entries,
            }),
            false,
            "attach",
          );
          return true;
        },
        detach: (instanceId, leaving) => {
          if (get().attachedTo !== instanceId || view !== leaving) return;
          view = null;
          set({ attachedTo: null }, false, "detach");
        },
        push: (...alerts) => {
          if (alerts.length === 0) return;
          const entries = alerts.map(
            (alert): AlertEntry => ({ ...alert, renderKey: ++nextRenderKey, status: "idle", presented: false }),
          );
          // Armed first: the new entry may render as soon as it is inserted.
          view?.armPush(entries[entries.length - 1]);
          get().insert(entries);
        },
        dismiss: (id) => {
          const remove = () => get().remove(id);
          if (view) view.dismiss(id, remove);
          else remove();
        },
        undo: async (id) => {
          const entry = get().entries.find((candidate) => candidate.id === id);
          if (!entry?.undo || entry.status === "undoing") return;
          const { renderKey, undo } = entry;
          // The table, not its view: a re-attach by the same table replaces the view but keeps the focus work there.
          const origin = get().attachedTo;
          get().update(id, { status: "undoing" });
          let outcome: { failed: false } | { failed: true; failure: string | undefined };
          try {
            await undo.run();
            outcome = { failed: false };
          } catch (error) {
            outcome = { failed: true, failure: describeFailure(undo, error) };
          }
          // A replaced or dismissed alert keeps its replacement; a detached table takes no focus.
          if (!get().entries.some((candidate) => candidate.renderKey === renderKey)) return;
          const live = origin !== null && origin === get().attachedTo ? view : null;
          const commit = live ? live.commit : (change: () => void) => change();
          if (outcome.failed) {
            const { failure } = outcome;
            commit(() => get().update(id, { status: "failed", failure }));
            live?.undoFailed(entry);
            return;
          }
          commit(() => get().remove(id));
          live?.undone(entry);
        },
      }),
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
