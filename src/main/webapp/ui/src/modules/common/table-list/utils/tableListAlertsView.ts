import { clamp } from "es-toolkit";
import { flushSync } from "react-dom";
import type { TableListAlertsStore, TableListAlertsView } from "@/modules/common/stores/tableListAlertsStore";

const focusableSelector = "a[href], button:not(:disabled), input:not(:disabled), [tabindex]:not([tabindex='-1'])";

/**
 * The first candidate the page shows; the table and card presentations both render, one hidden by CSS.
 * Without a layout engine (jsdom) nothing has client rects, so the first candidate stands in.
 */
function firstShown<TElement extends Element>(candidates: readonly TElement[]): TElement | undefined {
  const shown = candidates.find((element) => element.getClientRects().length > 0);
  return shown ?? (document.body.getClientRects().length === 0 ? candidates[0] : undefined);
}

/** Matches in this table, leaving out those of a table nested inside it. */
function ownElements(root: Element, selector: string): HTMLElement[] {
  return [...root.querySelectorAll<HTMLElement>(selector)].filter(
    (element) => element.closest("[data-table-list]") === root,
  );
}

/** The first visible control in a row's actions, leaving out those of a table nested in the actions. */
function rowActionsFocusTarget(root: Element, rowId: string): HTMLElement | undefined {
  return firstShown(
    ownElements(root, "[data-table-list-row-actions]")
      .filter((actions) => actions.dataset.tableListRowActions === rowId)
      .flatMap((actions) => [...actions.querySelectorAll<HTMLElement>(focusableSelector)])
      .filter((candidate) => candidate.closest("[data-table-list]") === root),
  );
}

function focusIsLost(): boolean {
  return document.activeElement === null || document.activeElement === document.body;
}

function alertElements(stack: Element): HTMLElement[] {
  return [...stack.querySelectorAll<HTMLElement>("[data-table-list-alert-key]")];
}

/** With no alert left and no row to return to, the table's Filters control, else its search. */
function fallbackControl(root: Element): HTMLElement | undefined {
  return firstShown(ownElements(root, "[data-table-list-filters]")) ?? firstShown(ownElements(root, "input"));
}

export type TableListAlertsDomView = TableListAlertsView & {
  /** Called once an entry has committed in the stack: the newest may take focus, then it counts as presented. */
  present: (renderKey: number) => void;
  /** Stops every watcher; the view then does no more focus work. */
  dispose: () => void;
};

/** The focus work for one attachment of a table to its alerts store. */
export function createTableListAlertsView({
  root,
  stack,
  store,
  label,
}: {
  root: HTMLElement;
  /** The table's live region, which holds only this table's alerts. */
  stack: () => HTMLElement | null;
  store: TableListAlertsStore;
  label: string;
}): TableListAlertsDomView {
  let disposed = false;
  // One focus watcher at a time: starting one cancels the previous.
  let stopWatcher: (() => void) | null = null;
  const followers = new Set<() => void>();

  const cancelWatcher = () => {
    stopWatcher?.();
    stopWatcher = null;
  };
  const watch = (onChange: () => boolean, timeout: number, onTimeout?: () => void) => {
    cancelWatcher();
    const observer = new MutationObserver(() => {
      if (onChange()) stop();
    });
    const timer = window.setTimeout(() => {
      stop();
      onTimeout?.();
    }, timeout);
    const stop = () => {
      observer.disconnect();
      window.clearTimeout(timer);
      if (stopWatcher === stop) stopWatcher = null;
    };
    observer.observe(root, { childList: true, subtree: true });
    stopWatcher = stop;
  };

  /**
   * Focuses what `find` returns. A table can render a row's controls once more after new rows commit,
   * replacing the focused element, and removal does not blur in every engine; so for a moment, follow
   * the target if focus has fallen back to the page.
   */
  const focusAndFollow = (find: () => HTMLElement | undefined) => {
    const target = find();
    target?.focus();
    if (!target) return;
    const observer = new MutationObserver(() => {
      if (target.isConnected) return;
      stop();
      if (focusIsLost()) find()?.focus();
    });
    const timer = window.setTimeout(() => stop(), 1000);
    const stop = () => {
      observer.disconnect();
      window.clearTimeout(timer);
      followers.delete(stop);
    };
    observer.observe(root, { childList: true, subtree: true });
    followers.add(stop);
  };

  const alertByKey = (renderKey: number | string) => {
    const container = stack();
    return container
      ? alertElements(container).find((alert) => alert.dataset.tableListAlertKey === String(renderKey))
      : undefined;
  };

  // Only take focus once the control that acted has gone, so a persistent toolbar or bulk-action button keeps
  // it. The acting control may leave with this alert's render or a moment later, for example after a refetch.
  const focusWhenFree = (renderKey: number) => {
    const take = () => {
      const alert = alertByKey(renderKey);
      if (!alert || !focusIsLost()) return false;
      alert.focus();
      return true;
    };
    if (take()) cancelWatcher();
    else watch(take, 2000);
  };

  return {
    label,
    armPush: (entry) => {
      if (!disposed) focusWhenFree(entry.renderKey);
    },
    present: (renderKey) => {
      if (disposed) return;
      const { entries, markPresented } = store.getState();
      const entry = entries.find((candidate) => candidate.renderKey === renderKey);
      if (!entry || entry.presented) return;
      // The newest entry gets the focus rule now, which covers one pushed before this table attached.
      if (entries[0] === entry) focusWhenFree(renderKey);
      markPresented([renderKey]);
    },
    dismiss: (id, commit) => {
      const container = stack();
      const shown = disposed || !container ? [] : alertElements(container);
      const index = shown.findIndex((alert) => alert.dataset.tableListAlert === id);
      // Only a dismissal from inside the alert moves focus; a programmatic one leaves the acting control focused.
      if (index === -1 || !shown[index].contains(document.activeElement)) {
        commit();
        return;
      }
      const remaining = shown.filter((_, position) => position !== index);
      const neighbour = remaining[clamp(index, 0, remaining.length - 1)]?.dataset.tableListAlertKey;
      flushSync(commit);
      (neighbour === undefined ? fallbackControl(root) : alertByKey(neighbour))?.focus();
    },
    commit: (change) => flushSync(change),
    undoFailed: (entry) => {
      if (!disposed) alertByKey(entry.renderKey)?.focus();
    },
    undone: (entry) => {
      if (disposed) return;
      const rowId = entry.undo?.focusRowId;
      if (rowId === undefined) {
        fallbackControl(root)?.focus();
        return;
      }
      const focusRow = () => focusAndFollow(() => rowActionsFocusTarget(root, rowId) ?? fallbackControl(root));
      if (rowActionsFocusTarget(root, rowId)) {
        focusRow();
        return;
      }
      // A row brought back by an undo appears once the table refetches; wait for it, but not forever.
      watch(
        () => {
          if (!rowActionsFocusTarget(root, rowId)) return false;
          focusRow();
          return true;
        },
        5000,
        () => fallbackControl(root)?.focus(),
      );
    },
    dispose: () => {
      disposed = true;
      cancelWatcher();
      for (const stop of followers) stop();
    },
  };
}
