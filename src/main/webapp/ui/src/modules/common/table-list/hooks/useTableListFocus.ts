import { createContext, useCallback, useLayoutEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { type CheckOptions, isFocusable, tabbable } from "tabbable";
import type { TableListAlertsStore, TableListAlertsView } from "@/modules/common/stores/tableListAlertsStore";
import type { TableListControlPanel } from "../components/TableListToolbar";

/** Records a committed alert item's node by render key; the returned cleanup unregisters it. */
export type TableListFocusRegistry = {
  register: (renderKey: number, node: HTMLElement) => () => void;
};

/** Lets a table's alert items register with its focus handling; absent outside a table. */
export const TableListFocusContext = createContext<TableListFocusRegistry | null>(null);

type Target = { kind: "alert"; renderKey: number } | { kind: "row"; rowId: string } | { kind: "fallback" };

/**
 * A request without a timer is one-shot: it resolves in the pass it is created in or is dropped. A timed request also
 * keeps its deadline, so a pass that runs after a late timer does not act on it.
 */
type Request = { target: Target; onlyIfFocusLost: boolean; timer?: number; deadline?: number };

/** For a moment after a row control takes focus, its replacement takes focus back if the page dropped it. */
type Follow = { rowId: string; element: Element; timer: number; deadline: number };

type Attachment = {
  root: HTMLElement;
  store: TableListAlertsStore;
  request: Request | null;
  follow: Follow | null;
  /** Watches the table only while a request is pending or a follow is running. */
  observer: MutationObserver | null;
};

type FocusState = {
  nodes: Map<number, HTMLElement>;
  /** Keys committed and not yet marked presented; a key outlives its node until it is marked. */
  recorded: Set<number>;
  attachment: Attachment | null;
  passQueued: boolean;
};

const followMs = 1000;
const focusWhenFreeMs = 2000;
const restoredRowMs = 5000;

function focusIsLost(): boolean {
  return document.activeElement === null || document.activeElement === document.body;
}

/**
 * The table and card presentations both render, one hidden by CSS, so only shown controls count. Without a layout
 * engine (jsdom) nothing has client rects, so every candidate counts as shown and the first in DOM order stands in.
 */
function checkOptions(): CheckOptions {
  return { displayCheck: document.body.getClientRects().length === 0 ? "none" : "full" };
}

/** Matches in this table, leaving out those of a table nested inside it. */
function ownElements(root: Element, selector: string): HTMLElement[] {
  return [...root.querySelectorAll<HTMLElement>(selector)].filter(
    (element) => element.closest("[data-table-list]") === root,
  );
}

/** The first shown control in a row's actions, leaving out those of a table nested in the actions. */
function rowTarget(root: Element, rowId: string): HTMLElement | SVGElement | undefined {
  const options = checkOptions();
  return (
    ownElements(root, "[data-table-list-row-actions]")
      // Compared, not put in a selector, so ids with quotes or backslashes still match.
      .filter((actions) => actions.dataset.tableListRowActions === rowId)
      .flatMap((actions) => tabbable(actions, options))
      .find((control) => control.closest("[data-table-list]") === root)
  );
}

function firstShown(root: Element, selector: string): HTMLElement | undefined {
  const options = checkOptions();
  return ownElements(root, selector).find((element) => isFocusable(element, options));
}

/**
 * With no alert left and no row to return to, the table's Filters control, else its search, else its first other
 * toolbar control: these stay mounted whatever the view, unlike the Reset button.
 */
function fallbackTarget(root: Element): HTMLElement | undefined {
  return (
    firstShown(root, "[data-table-list-filters]") ??
    firstShown(root, "[data-table-list-search]") ??
    firstShown(root, "[data-table-list-panel-trigger]")
  );
}

function clearRequest(attachment: Attachment) {
  if (attachment.request?.timer !== undefined) window.clearTimeout(attachment.request.timer);
  attachment.request = null;
}

function endFollow(attachment: Attachment) {
  if (attachment.follow) window.clearTimeout(attachment.follow.timer);
  attachment.follow = null;
}

/** Ends a timed request that ran out; a row that never came back hands focus to the fallback. */
function expireRequest(attachment: Attachment) {
  const target = attachment.request?.target;
  clearRequest(attachment);
  if (target?.kind === "row") fallbackTarget(attachment.root)?.focus();
}

/** Replaces the pending request; a follow carries on. */
function setRequest(state: FocusState, attachment: Attachment, target: Target, onlyIfFocusLost = false, ms?: number) {
  clearRequest(attachment);
  const request: Request = { target, onlyIfFocusLost };
  if (ms !== undefined) {
    request.deadline = performance.now() + ms;
    request.timer = window.setTimeout(() => {
      if (attachment.request !== request) return;
      expireRequest(attachment);
      syncObserver(state, attachment);
    }, ms);
  }
  attachment.request = request;
}

function startFollow(state: FocusState, attachment: Attachment, rowId: string, element: Element) {
  endFollow(attachment);
  const follow: Follow = {
    rowId,
    element,
    deadline: performance.now() + followMs,
    timer: window.setTimeout(() => {
      if (attachment.follow !== follow) return;
      endFollow(attachment);
      syncObserver(state, attachment);
    }, followMs),
  };
  attachment.follow = follow;
}

function syncObserver(state: FocusState, attachment: Attachment) {
  const active = attachment.request !== null || attachment.follow !== null;
  if (active && !attachment.observer) {
    attachment.observer = new MutationObserver(() => runPass(state, attachment));
    attachment.observer.observe(attachment.root, { childList: true, subtree: true });
  } else if (!active && attachment.observer) {
    attachment.observer.disconnect();
    attachment.observer = null;
  }
}

/**
 * Marks the recorded keys whose entries are still unpresented as presented. When the store's newest entry is among
 * them, it may take focus once the acting control has gone, for up to 2 s from now.
 */
function markPresented(state: FocusState, attachment: Attachment, startWindow: boolean) {
  const { entries, markPresented: mark } = attachment.store.getState();
  const unpresented = new Set(entries.filter(({ presented }) => !presented).map(({ renderKey }) => renderKey));
  const batch = [...state.recorded].filter((renderKey) => unpresented.has(renderKey));
  state.recorded.clear();
  if (batch.length === 0) return;
  mark(batch);
  const newest = entries[0].renderKey;
  // A restored row still on its way keeps the request: the undo asked for it explicitly. An alert shown meanwhile
  // does not take focus, and if the row never comes back the fallback does.
  if (startWindow && batch.includes(newest) && attachment.request?.target.kind !== "row")
    setRequest(state, attachment, { kind: "alert", renderKey: newest }, true, focusWhenFreeMs);
}

function resolveFollow(attachment: Attachment) {
  const { follow, root } = attachment;
  if (!follow) return;
  if (performance.now() >= follow.deadline) {
    endFollow(attachment);
    return;
  }
  if (follow.element.isConnected) return;
  endFollow(attachment);
  // Removal does not blur in every engine, and focus that moved on elsewhere stays there.
  if (focusIsLost()) (rowTarget(root, follow.rowId) ?? fallbackTarget(root))?.focus();
}

function resolveRequest(state: FocusState, attachment: Attachment) {
  const { request, root } = attachment;
  if (!request) return;
  if (request.deadline !== undefined && performance.now() >= request.deadline) {
    expireRequest(attachment);
    return;
  }
  const { target } = request;
  if (target.kind === "fallback") {
    clearRequest(attachment);
    fallbackTarget(root)?.focus();
    return;
  }
  if (target.kind === "alert") {
    const node = state.nodes.get(target.renderKey);
    if (node && (!request.onlyIfFocusLost || focusIsLost())) {
      clearRequest(attachment);
      node.focus();
      return;
    }
  } else {
    const control = rowTarget(root, target.rowId);
    if (control) {
      clearRequest(attachment);
      control.focus();
      startFollow(state, attachment, target.rowId, control);
      return;
    }
  }
  if (request.timer === undefined) clearRequest(attachment);
}

function runPass(state: FocusState, attachment: Attachment) {
  if (state.attachment !== attachment) return;
  markPresented(state, attachment, true);
  resolveFollow(attachment);
  resolveRequest(state, attachment);
  syncObserver(state, attachment);
}

function requestFocus(state: FocusState, attachment: Attachment, target: Target, ms?: number) {
  if (state.attachment !== attachment) return;
  // Alerts committed before the request (an undo that pushes one) start their window first, so the request wins.
  markPresented(state, attachment, true);
  setRequest(state, attachment, target, false, ms);
  runPass(state, attachment);
}

/** Runs one pass after the commit, so every registration of the commit is in before anything resolves. */
function schedulePass(state: FocusState) {
  if (state.passQueued) return;
  state.passQueued = true;
  queueMicrotask(() => {
    state.passQueued = false;
    if (state.attachment) runPass(state, state.attachment);
  });
}

function createFocusState(): FocusState {
  return { nodes: new Map(), recorded: new Set(), attachment: null, passQueued: false };
}

/**
 * Moves focus for a table's alerts: to a new alert once the acting control has gone, to a neighbour when one is
 * dismissed from inside, and to the row an undo brings back. Alert items register through `TableListFocusContext`;
 * `attach` attaches the table root to the store and returns the release.
 */
export function useTableListFocus(
  store: TableListAlertsStore,
  instanceId: string,
  label: string,
): {
  attach: (root: HTMLElement) => () => void;
  registry: TableListFocusRegistry;
  /** Focuses the toolbar control that opens `panel`, once the panel it opened has closed. */
  focusPanelTrigger: (panel: TableListControlPanel) => void;
  /** Focuses the fallback control after a reset removed the Reset button; it wins over an alert the reset showed. */
  focusAfterReset: () => void;
} {
  const [state] = useState(createFocusState);
  // Read when another table clashes, so a relabel does not re-attach and drop pending focus work.
  const labelRef = useRef(label);
  useLayoutEffect(() => {
    labelRef.current = label;
  });
  const [registry] = useState<TableListFocusRegistry>(() => ({
    register: (renderKey, node) => {
      state.nodes.set(renderKey, node);
      state.recorded.add(renderKey);
      schedulePass(state);
      return () => {
        if (state.nodes.get(renderKey) === node) state.nodes.delete(renderKey);
        schedulePass(state);
      };
    },
  }));

  const attach = useCallback(
    (root: HTMLElement) => {
      const attachment: Attachment = { root, store, request: null, follow: null, observer: null };
      const live = () => state.attachment === attachment;
      const view: TableListAlertsView = {
        get label() {
          return labelRef.current;
        },
        dismiss: (id, commit) => {
          const { entries } = store.getState();
          const index = entries.findIndex((entry) => entry.id === id);
          const node = live() && index !== -1 ? state.nodes.get(entries[index].renderKey) : undefined;
          // Only a dismissal from inside the alert moves focus; any other leaves the acting control focused.
          if (!node?.contains(document.activeElement)) {
            commit();
            return;
          }
          const neighbour = entries[index + 1] ?? entries[index - 1];
          flushSync(commit);
          ((neighbour && state.nodes.get(neighbour.renderKey)) ?? fallbackTarget(root))?.focus();
        },
        commit: (change) => flushSync(change),
        undoFailed: (entry) => requestFocus(state, attachment, { kind: "alert", renderKey: entry.renderKey }),
        undone: (entry) => {
          const rowId = entry.undo?.focusRowId;
          if (rowId === undefined) requestFocus(state, attachment, { kind: "fallback" });
          // A row brought back by an undo appears once the table refetches; wait for it, but not forever.
          else requestFocus(state, attachment, { kind: "row", rowId }, restoredRowMs);
        },
      };
      if (!store.getState().attach(instanceId, view)) return () => undefined;
      state.attachment = attachment;
      // Alert items commit before the table root, so ones shown in the commit that attaches are recorded already.
      runPass(state, attachment);
      return () => {
        // Marked now: a table that takes the store in the next synchronous commit drops what this one showed.
        markPresented(state, attachment, false);
        clearRequest(attachment);
        endFollow(attachment);
        syncObserver(state, attachment);
        state.attachment = null;
        store.getState().detach(instanceId, view);
      };
    },
    [instanceId, state, store],
  );

  const focusPanelTrigger = useCallback(
    (panel: TableListControlPanel) => {
      const root = state.attachment?.root;
      if (!root) return;
      // Compared, not put in a selector, as row ids are.
      const options = checkOptions();
      ownElements(root, "[data-table-list-panel-trigger]")
        .find((element) => element.dataset.tableListPanelTrigger === panel && isFocusable(element, options))
        ?.focus();
    },
    [state],
  );

  const focusAfterReset = useCallback(() => {
    if (state.attachment) requestFocus(state, state.attachment, { kind: "fallback" });
  }, [state]);

  return { attach, registry, focusPanelTrigger, focusAfterReset };
}
