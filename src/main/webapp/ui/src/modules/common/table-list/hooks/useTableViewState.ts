import { useInsertionEffect, useRef, useState } from "react";
import type { ResolvedCollectionConfig } from "@/modules/common/collection/config";
import { serializeRsqlExpression } from "../rsql";
import type { CollectionQueryState, FilterExpression } from "../types";
import { nonDefaultColumns, nonDefaultSorting, serializeFilters, serializeSorting } from "../utils/queryString";
import type { ParsedTableView, RawTableView } from "../utils/viewStorage";
import type { TableViewStore } from "./useTableViewStore";

export type TableListFeatureSelection = {
  filtering?: boolean;
  sorting?: boolean;
  pagination?: boolean;
  columns?: boolean;
};

/**
 * The hook's view of the store. `seen` is the raw view signature the view belongs to. `blocked` keeps the state that
 * adoption builds on but shows the base; `rejected` shows its pending edit with the table's error state until a valid
 * edit or a navigation replaces it.
 */
export type ViewState<TDocument> =
  | { kind: "blocked"; seen: string; state: CollectionQueryState<TDocument> }
  | { kind: "ready"; seen: string; state: CollectionQueryState<TDocument> }
  | {
      kind: "rejected";
      seen: string;
      state: CollectionQueryState<TDocument>;
      pending: CollectionQueryState<TDocument>;
    };

/** Applies the parsed raw view to a state. */
type Adopt<TDocument> = (state: CollectionQueryState<TDocument>) => CollectionQueryState<TDocument>;

export type ViewEvent<TDocument> =
  /** The raw view signature changed. `adopt` is `null` while the new view cannot be adopted. */
  | { type: "navigate"; seen: string; adopt: Adopt<TDocument> | null }
  /** The raw view at the same signature can now be adopted. */
  | { type: "resolve"; adopt: Adopt<TDocument> }
  /** An edit that was written as the view with this signature. */
  | { type: "accept"; seen: string; state: CollectionQueryState<TDocument> }
  | { type: "reject"; pending: CollectionQueryState<TDocument> };

/**
 * The next view, or `view` itself when the event changes nothing. Navigation always wins: it drops a pending edit,
 * even when the new view is blocked. An accepted edit replaces any view, so a setter whose committed view is not the
 * hook's latest one writes over it. A rejection while blocked is dropped.
 */
export function transition<TDocument>(view: ViewState<TDocument>, event: ViewEvent<TDocument>): ViewState<TDocument> {
  switch (event.type) {
    case "navigate":
      return event.adopt === null
        ? { kind: "blocked", seen: event.seen, state: view.state }
        : { kind: "ready", seen: event.seen, state: event.adopt(view.state) };
    case "resolve":
      return view.kind === "blocked" ? { kind: "ready", seen: view.seen, state: event.adopt(view.state) } : view;
    case "accept":
      return { kind: "ready", seen: event.seen, state: event.state };
    case "reject":
      return view.kind === "blocked"
        ? view
        : { kind: "rejected", seen: view.seen, state: view.state, pending: event.pending };
  }
}

function withPageReset<TDocument>(
  previous: CollectionQueryState<TDocument>,
  next: CollectionQueryState<TDocument>,
): CollectionQueryState<TDocument> {
  const changed =
    serializeFilters(previous.filters) !== serializeFilters(next.filters) ||
    serializeSorting(previous.sorting) !== serializeSorting(next.sorting);
  return changed && next.page.pageIndex !== 0 ? { ...next, page: { ...next.page, pageIndex: 0 } } : next;
}

/**
 * The filters, sorting and columns a parsed view gives the table. An absent or invalid (`null`) member, or one of a
 * disabled feature, takes the base value.
 */
export function viewQueryMembers<TDocument>(
  base: CollectionQueryState<TDocument>,
  parsed: ParsedTableView<TDocument>,
  features?: TableListFeatureSelection,
  normalize?: (expression: FilterExpression<TDocument> | null) => FilterExpression<TDocument> | null,
): Pick<CollectionQueryState<TDocument>, "filters" | "sorting" | "visibleFields"> {
  const enabled = (feature: keyof TableListFeatureSelection) => features?.[feature] !== false;
  const filters = enabled("filtering")
    ? { search: parsed.search ?? base.filters.search, expression: parsed.where ?? base.filters.expression }
    : base.filters;
  return {
    filters: normalize ? { ...filters, expression: normalize(filters.expression) } : filters,
    sorting: enabled("sorting") ? (parsed.sort ?? base.sorting) : base.sorting,
    visibleFields: enabled("columns") ? (parsed.columns ?? base.visibleFields) : base.visibleFields,
  };
}

/**
 * The table's query state, adopted from the store's raw view during render and committed back to it by every
 * setter. `parsed` is `null` while the raw view cannot be adopted (blocked): the state is then `base` and
 * edits are ignored until the view resolves or `store.remove()` clears it. An invalid (`null`) member of `parsed`
 * takes the base value like an absent one.
 */
export function useTableViewState<TDocument>({
  config,
  base,
  store,
  parsed,
  features,
  normalizeFilterExpression,
  reject,
}: {
  config: ResolvedCollectionConfig<TDocument>;
  base: CollectionQueryState<TDocument>;
  store: TableViewStore;
  parsed: ParsedTableView<TDocument> | null;
  features?: TableListFeatureSelection;
  normalizeFilterExpression?: (expression: FilterExpression<TDocument> | null) => FilterExpression<TDocument> | null;
  /** The reason a state cannot be requested, or `null`. A rejected edit stays pending and is not written. */
  reject?: (state: CollectionQueryState<TDocument>) => unknown;
}) {
  const enabled = (feature: keyof TableListFeatureSelection) => features?.[feature] !== false;
  const normalize = (state: CollectionQueryState<TDocument>): CollectionQueryState<TDocument> =>
    normalizeFilterExpression
      ? { ...state, filters: { ...state.filters, expression: normalizeFilterExpression(state.filters.expression) } }
      : state;
  const adopt = (current: CollectionQueryState<TDocument>, view: ParsedTableView<TDocument>) =>
    withPageReset(current, { ...current, ...viewQueryMembers(base, view, features, normalizeFilterExpression) });
  const serialize = (state: CollectionQueryState<TDocument>): RawTableView => ({
    search: enabled("filtering") ? state.filters.search || null : null,
    where:
      enabled("filtering") && state.filters.expression !== null
        ? serializeRsqlExpression(state.filters.expression)
        : null,
    columns: enabled("columns") ? nonDefaultColumns(state.visibleFields, config.defaultColumns) : null,
    sort: enabled("sorting") ? nonDefaultSorting(state.sorting, config.defaultSort ?? []) : null,
  });

  const adoptParsed: Adopt<TDocument> | null = parsed === null ? null : (state) => adopt(state, parsed);
  const [view, setView] = useState<ViewState<TDocument>>(() => {
    const initial: ViewState<TDocument> = { kind: "blocked", seen: store.rawSignature, state: base };
    return adoptParsed === null ? initial : transition(initial, { type: "resolve", adopt: adoptParsed });
  });
  // Adopt a new raw view during render.
  let current = view;
  if (current.seen !== store.rawSignature)
    current = transition(current, { type: "navigate", seen: store.rawSignature, adopt: adoptParsed });
  else if (adoptParsed !== null) current = transition(current, { type: "resolve", adopt: adoptParsed });
  if (current !== view) setView(current);

  const blocked = current.kind === "blocked";
  const pending = current.kind === "rejected" ? current.pending : null;
  const state = blocked ? base : (pending ?? current.state);
  // Never read during render: two setters in one handler compose on the first one's result.
  const latest = useRef({ state, blocked, raw: store.raw });
  // Publish only a committed render, before its ref attachments and layout effects run. Descendants' ref detaches
  // and layout effect cleanups earlier in the same commit still see the previous commit.
  useInsertionEffect(() => {
    latest.current = { state, blocked, raw: store.raw };
  });
  // A retained setter must not write the old table's view into whatever page replaced it. React destroys insertion
  // effects only when the fiber is deleted, not when Suspense or `<Activity>` hides it, so edits made while hidden
  // still land.
  const unmounted = useRef(false);
  useInsertionEffect(
    () => () => {
      unmounted.current = true;
    },
    [],
  );

  const commit = (update: (state: CollectionQueryState<TDocument>) => CollectionQueryState<TDocument>) => {
    if (unmounted.current || latest.current.blocked) return;
    const previous = latest.current.state;
    const next = withPageReset(previous, normalize(update(previous)));
    latest.current = { ...latest.current, state: next };
    if ((reject?.(next) ?? null) !== null) {
      setView((existing) => transition(existing, { type: "reject", pending: next }));
      return;
    }
    const raw = serialize(next);
    const signature = store.signatureOf(raw);
    setView((existing) => transition(existing, { type: "accept", seen: signature, state: next }));
    if (store.signatureOf(latest.current.raw) !== signature) {
      latest.current = { ...latest.current, raw };
      store.write(raw);
    }
  };

  return { state, blocked, pending, commit };
}
