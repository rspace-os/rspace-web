import { useQuery } from "@tanstack/react-query";
import { useMemo, useState } from "react";
import type { ApiV2CollectionParams, ApiV2ListOperation } from "@/modules/common/api/v2/apiV2Resources";
import type { ApiV2FilterResource } from "@/modules/common/api/v2/apiV2Where";
import type {
  CollectionConfig,
  FieldConfig,
  FieldName,
  ResolvedCollectionConfig,
} from "@/modules/common/collection/config";
import { type ApiV2CollectionAdapter, buildApiV2CollectionAdapter } from "../api-v2/adapter";
import type { ApiV2CollectionMetadata } from "../api-v2/metadata";
import { useApiV2RuntimeFields } from "../api-v2/queries";
import {
  type ApiV2CollectionFetchOptions,
  type ApiV2CollectionProjection,
  type ApiV2CollectionResourceOf,
  type ApiV2FilterResourceOf,
  type ApiV2Row,
  apiV2CollectionRequestParams,
  type FixedGuarantee,
  projectedState,
} from "../api-v2/requestParams";
import type { ApiV2DocumentMapping, ApiV2DocumentSchema } from "../api-v2/schema";
import type { TableViewDescriptor } from "../persistence";
import { rsqlSelectors } from "../rsql";
import type { CollectionQueryState, FilterExpression, TableListProps, TableListRestoredViewIssue } from "../types";
import { columnSelectors } from "../utils/queryString";
import { normalizeRelationshipFilterValues } from "../utils/relationshipFilterValues";
import { type ParsedTableView, parseRawTableView, type RawTableView } from "../utils/viewStorage";
import {
  initialQueryState,
  tableListResult,
  type UseTableListOptions,
  type UseTableListResult,
  useTableListQuery,
} from "./useTableList";
import { useTableViewState, viewQueryMembers } from "./useTableViewState";
import { type TableViewStore, useLocalTableView, useUrlTableView } from "./useTableViewStore";

type TableOptions<TRow extends Record<string, unknown>> = Omit<UseTableListOptions<TRow>, "config" | "dataSource">;

function collectFilterFields<TDocument>(expression: FilterExpression<TDocument> | null, into: Set<string>): void {
  if (expression === null) return;
  if (expression.kind === "comparison") {
    into.add(expression.field);
    return;
  }
  for (const child of expression.children) collectFilterFields(child, into);
}

/**
 * The selectors an encoded view and the initial state name, whose runtime fields must be discovered before the view is
 * parsed, so unresolved fields never erase saved rules.
 */
function discoverySelectors<TRow extends Record<string, unknown>>(
  raw: Pick<RawTableView, "where" | "columns">,
  initialState: TableOptions<TRow>["initialState"],
): string[] {
  const selectors = new Set([
    ...(raw.where === null ? [] : rsqlSelectors(raw.where)),
    ...(raw.columns === null ? [] : columnSelectors(raw.columns)),
  ]);
  for (const name of initialState?.visibleFields ?? []) selectors.add(String(name));
  collectFilterFields(initialState?.filters?.expression ?? null, selectors);
  return [...selectors];
}

/** A parsed view without the members of disabled features, so their invalid values never block the table. */
function gatedView<T>(
  parsed: ParsedTableView<T>,
  enabled: (feature: "filtering" | "sorting" | "columns") => boolean,
): ParsedTableView<T> {
  return {
    search: enabled("filtering") ? parsed.search : undefined,
    where: enabled("filtering") ? parsed.where : undefined,
    sort: enabled("sorting") ? parsed.sort : undefined,
    columns: enabled("columns") ? parsed.columns : undefined,
  };
}

type ApiV2TableListQueryOptions = {
  staleTime?: number;
  gcTime?: number;
  retry?: boolean | number;
  refetchInterval?: number | false;
  keepPreviousData?: boolean;
};

/**
 * The total row count that labels pagination, and a refetch that refreshes it only while `enabled`. Count identity
 * excludes paging and projection, and prefix invalidation after writes refreshes it along with the current page. It
 * goes stale with the list query, so another tab's changes cannot leave an old total beside fresh rows. `parameters`
 * is only called while `enabled`.
 */
function useApiV2Totals<R extends ApiV2FilterResource>({
  list,
  enabled,
  parameters,
  selectRowCount,
  query,
}: {
  list: ApiV2ListOperation<R>;
  enabled: boolean;
  parameters: () => ApiV2CollectionParams<R>;
  selectRowCount: (body: unknown) => number;
  query: Pick<ApiV2TableListQueryOptions, "staleTime" | "gcTime" | "refetchInterval" | "retry"> | undefined;
}): { rowCount: number | undefined; refetch: () => Promise<unknown> } {
  // Plain useQuery: the optional total only labels pagination; the table owns loading and errors.
  const totals = useQuery({
    queryKey: enabled ? list.queryKey(parameters()) : list.queryKey(),
    enabled,
    staleTime: query?.staleTime,
    gcTime: query?.gcTime,
    refetchInterval: query?.refetchInterval,
    retry: query?.retry,
    queryFn: ({ signal }) => list.request(parameters(), { signal }),
    select: selectRowCount,
  });
  return { rowCount: totals.data, refetch: async () => (enabled ? totals.refetch() : undefined) };
}

/** The restored-view issue for a restore problem, or none. */
function restoredViewIssueFor(
  problem: TableListRestoredViewIssue["kind"] | null,
  raw: Pick<RawTableView, "where" | "columns">,
  retry: () => unknown,
  remove: () => void,
): TableListRestoredViewIssue | undefined {
  if (problem === null) return undefined;
  return {
    kind: problem,
    encoded: raw.where ?? raw.columns ?? "",
    retry: () => {
      void retry();
    },
    remove,
  };
}

/**
 * The table props with the API v2 status applied in order. A request the query codec rejects is an error. Pending
 * runtime fields then show loading with every control off, replacing `features`; otherwise a restored view that cannot
 * be used shows its issue. A later status keeps an earlier `error`.
 */
export function withApiV2Status<TRow extends Record<string, unknown>>(
  props: TableListProps<TRow>,
  {
    requestError,
    pending,
    restoredViewIssue,
  }: { requestError: unknown; pending: boolean; restoredViewIssue: TableListRestoredViewIssue | undefined },
): TableListProps<TRow> {
  const withRequestError: TableListProps<TRow> =
    requestError === null ? props : { ...props, status: "error", error: requestError };
  if (pending) {
    return {
      ...withRequestError,
      status: "loading",
      features: { filtering: false, columns: false, sorting: false, pagination: false },
    };
  }
  if (restoredViewIssue !== undefined) return { ...withRequestError, status: "error", restoredViewIssue };
  return withRequestError;
}

/**
 * The hook options. The row type comes from `request.projection` alone (`P`); every other row position is `NoInfer`, so
 * a renderer cannot widen the guarantee. A fixed `P` requires the request that selects it.
 */
export type UseApiV2TableListOptions<
  TDocument extends Record<string, unknown>,
  TEntry extends ApiV2CollectionResourceOf<TEntry>,
  TId extends FieldName<TDocument> = FieldName<TDocument>,
  TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TSchema extends ApiV2DocumentSchema<TDocument> = ApiV2DocumentSchema<TDocument>,
  P extends ApiV2CollectionProjection<TDocument> = "visible",
> = ApiV2TableListBaseOptions<TDocument, TEntry, TId, TTitle, TSchema, P> &
  ([FixedGuarantee<P>] extends [never] ? unknown : { request: { projection: P } });

type ApiV2TableListBaseOptions<
  TDocument extends Record<string, unknown>,
  TEntry extends ApiV2CollectionResourceOf<TEntry>,
  TId extends FieldName<TDocument>,
  TTitle extends FieldName<TDocument>,
  TSchema extends ApiV2DocumentSchema<TDocument>,
  P extends ApiV2CollectionProjection<TDocument>,
> = {
  resource: TEntry;
  // tsc does not measure the recursive configuration type as contravariant in its row, so `fields` is restated to make it
  // compare each renderer against the row.
  config: CollectionConfig<TDocument, TId, TTitle, NoInfer<ApiV2Row<TDocument, TId, TTitle, P>>> & {
    fields: readonly FieldConfig<TDocument, NoInfer<ApiV2Row<TDocument, TId, TTitle, P>>>[];
  };
  request?: ApiV2CollectionFetchOptions<
    TDocument,
    ApiV2FilterResourceOf<NoInfer<TEntry>>,
    NoInfer<ApiV2Row<TDocument, TId, TTitle, P>>,
    P
  >;
  metadata?: ApiV2CollectionMetadata<TDocument>;
  /** Recover page-owned presets after parsing, before queries or saved-view validation. */
  normalizeFilterExpression?: (expression: FilterExpression<TDocument> | null) => FilterExpression<TDocument> | null;
  table?: TableOptions<NoInfer<ApiV2Row<TDocument, TId, TTitle, P>>>;
  query?: ApiV2TableListQueryOptions;
} & ApiV2DocumentMapping<TDocument, TSchema, TEntry>;

export type UseApiV2TableListResult<
  TDocument extends Record<string, unknown>,
  TRow extends Record<string, unknown>,
  R extends ApiV2FilterResource = never,
> = UseTableListResult<TRow> & {
  adapter: ApiV2CollectionAdapter<TDocument, R>;
};

export type UsePersistedApiV2TableListOptions<
  TDocument extends Record<string, unknown>,
  TEntry extends ApiV2CollectionResourceOf<TEntry>,
  TId extends FieldName<TDocument> = FieldName<TDocument>,
  TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TSchema extends ApiV2DocumentSchema<TDocument> = ApiV2DocumentSchema<TDocument>,
  P extends ApiV2CollectionProjection<TDocument> = "visible",
> = UseApiV2TableListOptions<TDocument, TEntry, TId, TTitle, TSchema, P> & {
  /** The table's descriptor, also spread into its route with `tableViewRouteOptions`. */
  persistence: TableViewDescriptor<"issue">;
};

function useApiV2TableListFromStore<
  TDocument extends Record<string, unknown>,
  TEntry extends ApiV2CollectionResourceOf<TEntry>,
  const TId extends FieldName<TDocument> = FieldName<TDocument>,
  const TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TSchema extends ApiV2DocumentSchema<TDocument> = ApiV2DocumentSchema<TDocument>,
  const P extends ApiV2CollectionProjection<TDocument> = "visible",
>(
  options: ApiV2TableListBaseOptions<TDocument, TEntry, TId, TTitle, TSchema, P>,
  store: TableViewStore,
  persistence?: TableViewDescriptor,
): UseApiV2TableListResult<TDocument, ApiV2Row<TDocument, TId, TTitle, P>, ApiV2FilterResourceOf<TEntry>> {
  const {
    resource,
    config,
    documentSchema,
    request,
    metadata: suppliedMetadata,
    normalizeFilterExpression,
    table,
    query,
  } = options;
  type Row = ApiV2Row<TDocument, TId, TTitle, P>;
  const featureEnabled = (feature: "filtering" | "sorting" | "columns") => table?.features?.[feature] !== false;

  const { raw } = store;
  const fields = useApiV2RuntimeFields({
    resource,
    selectors: discoverySelectors(raw, table?.initialState),
    request,
    metadata: suppliedMetadata,
  });
  const { runtimeFields, selectRuntimeField } = fields;
  const dataScope = JSON.stringify([resource.name, fields.scope]);
  const adapter = useMemo(
    () =>
      buildApiV2CollectionAdapter<TDocument, ApiV2FilterResourceOf<TEntry>>({
        config,
        metadata: fields.metadata,
        runtimeFields,
        documentSchema,
        mapDocument: options.mapDocument,
      }),
    [config, documentSchema, options.mapDocument, fields.metadata, runtimeFields],
  );
  // The adapter erases the row type; the options' `config` type is what holds each renderer to `Row`.
  const rowConfig = adapter.config as unknown as ResolvedCollectionConfig<Row>;
  const [base] = useState(() => initialQueryState(rowConfig, table?.initialState));
  const projection = request?.projection ?? "visible";
  const guaranteed = [config.idField, config.useAsTitle, ...(projection === "visible" ? [] : projection.fixed)];
  const guaranteedKey = guaranteed.join(",");
  // A guaranteed name the request never selects (a virtual field, or an unconfigured one the API cannot project) fails
  // once at build time rather than on every response. Keyed on the names: an inline projection is new every render.
  useMemo(() => {
    const state = { ...base, visibleFields: [], page: { pageIndex: 0, pageSize: 1 } };
    const selected = new Set(adapter.selectedFields(projectedState(adapter, state, projection)));
    const missing = guaranteed.filter((name) => !selected.has(name));
    if (missing.length > 0) throw new Error(`API V2 table never selects guaranteed fields: ${missing.join(", ")}`);
  }, [adapter, guaranteedKey]);
  const recoverPresets = normalizeFilterExpression as
    | ((expression: FilterExpression<Row> | null) => FilterExpression<Row> | null)
    | undefined;
  // A URL or saved view's picker values are read as the picker writes them, so the first request matches an edit's.
  const normalizeExpression = (expression: FilterExpression<Row> | null): FilterExpression<Row> | null => {
    const recovered = recoverPresets ? recoverPresets(expression) : expression;
    return recovered && normalizeRelationshipFilterValues(recovered, rowConfig);
  };
  const parametersFor = (
    state: CollectionQueryState<Row>,
    totals = false,
  ): ApiV2CollectionParams<ApiV2FilterResourceOf<TEntry>> => ({
    ...apiV2CollectionRequestParams(adapter, state as unknown as CollectionQueryState<TDocument>, request),
    ...(totals ? { totals: true } : {}),
  });
  // The query codec throws for a state the metadata forbids (a limit, a wildcard, an invalid picker
  // value). Such a state must never be built while rendering, so callers check it here first.
  const attemptParams = (
    state: CollectionQueryState<Row>,
  ): { params: ApiV2CollectionParams<ApiV2FilterResourceOf<TEntry>> } | { error: unknown } => {
    try {
      return { params: parametersFor(state) };
    } catch (error) {
      return { error };
    }
  };
  const requestError = (state: CollectionQueryState<Row>): unknown => {
    const attempt = attemptParams(state);
    return "error" in attempt ? attempt.error : null;
  };
  const resolvedView = gatedView(parseRawTableView(raw, rowConfig), featureEnabled);
  const unresolved = resolvedView.where === null || resolvedView.sort === null || resolvedView.columns === null;
  const restoredState = (): CollectionQueryState<Row> => ({
    ...viewQueryMembers(base, resolvedView, table?.features, normalizeExpression),
    page: { pageIndex: 0, pageSize: 1 },
  });
  const restoreProblem: TableListRestoredViewIssue["kind"] | null =
    fields.error !== null
      ? "network"
      : store.malformed ||
          fields.missing.length > 0 ||
          // Ahead of restoredState(), which would take the base value for an invalid member.
          unresolved ||
          (!fields.pending && requestError(restoredState()) !== null)
        ? "invalid"
        : null;
  const blocked = fields.pending || restoreProblem !== null;
  const view = useTableViewState<Row>({
    config: rowConfig,
    base,
    store,
    features: table?.features,
    normalizeFilterExpression: normalizeExpression,
    reject: requestError,
    parsed: blocked ? null : resolvedView,
  });
  // The query hook reads only `view.state`, so one codec run per render serves the key, the request and `enabled`.
  const current = view.blocked ? null : attemptParams(view.state);
  const stateError = current !== null && "error" in current ? current.error : null;
  const totalState = (state: CollectionQueryState<Row>) => ({
    ...state,
    visibleFields: [],
    page: { pageIndex: 0, pageSize: 1 },
  });
  const parsePage = (body: unknown, state: CollectionQueryState<Row>) => {
    const projected = projectedState(adapter, state, projection);
    const page = adapter.parseResponse(body, adapter.selectedFields(projected));
    // Wire validation requires every selected field, so only a mapper that drops a guaranteed one fails here.
    for (const row of page.rows) {
      const missing = guaranteed.filter((name) => row[name] === undefined);
      if (missing.length > 0) throw new Error(`API V2 row mapping dropped guaranteed fields: ${missing.join(", ")}`);
    }
    request?.validateRows?.(page.rows);
    return page;
  };
  const tableOptions = {
    ...table,
    // A fixed projection ignores visible columns, so a field a renderer needs goes in the projection, not in
    // `dependencies`.
    config: rowConfig,
    dataSource: {
      type: "remote" as const,
      dataScope,
      queryKey: () =>
        current !== null && "params" in current ? resource.list.queryKey(current.params) : resource.list.queryKey(),
      wire: {
        request: (_state: CollectionQueryState<Row>, { signal }: { signal: AbortSignal }) => {
          // Unreachable: the query is disabled without parameters.
          if (current === null || !("params" in current)) throw new Error("API V2 table request without parameters");
          return resource.list.request(current.params, { signal });
        },
        select: parsePage,
      },
      ...query,
      enabled: current !== null && "params" in current,
    },
  };
  const result = tableListResult<Row>(
    tableOptions,
    view,
    useTableListQuery(rowConfig, view.state, tableOptions.dataSource),
    persistence,
  );
  const totals = useApiV2Totals({
    list: resource.list,
    enabled: !view.blocked && stateError === null,
    parameters: () => parametersFor(totalState(view.state), true),
    selectRowCount: (body) => {
      const { rowCount } = parsePage(body, totalState(view.state));
      if (rowCount === undefined) throw new Error("API V2 totals response omitted totalDocs");
      return rowCount;
    },
    query,
  });
  // A rejected edit shows the table's error state and keeps the last valid view in the URL and storage,
  // so the toolbar stays usable; the next valid edit writes and fetches again.
  const features = result.tableProps.features;
  const pagination = features.pagination === false ? false : { ...features.pagination, rowCount: totals.rowCount };
  const tableProps = withApiV2Status(
    { ...result.tableProps, features: { ...features, pagination } },
    {
      requestError: stateError,
      pending: fields.pending,
      restoredViewIssue: restoredViewIssueFor(restoreProblem, raw, fields.retry, store.remove),
    },
  );
  return {
    ...result,
    refetch: () => Promise.all([result.refetch(), totals.refetch()]),
    tableProps: {
      ...tableProps,
      runtimeFields: { definitions: runtimeFields, onSelect: selectRuntimeField },
      authScope: fields.scope,
    },
    adapter,
  };
}

/** An API v2 table whose view lives in component state only: it never touches the URL or browser storage. */
export function useApiV2TableList<
  TDocument extends Record<string, unknown>,
  TEntry extends ApiV2CollectionResourceOf<TEntry>,
  const TId extends FieldName<TDocument> = FieldName<TDocument>,
  const TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TSchema extends ApiV2DocumentSchema<TDocument> = ApiV2DocumentSchema<TDocument>,
  const P extends ApiV2CollectionProjection<TDocument> = "visible",
>(
  options: UseApiV2TableListOptions<TDocument, TEntry, TId, TTitle, TSchema, P>,
): UseApiV2TableListResult<TDocument, ApiV2Row<TDocument, TId, TTitle, P>, ApiV2FilterResourceOf<TEntry>> {
  return useApiV2TableListFromStore(options, useLocalTableView());
}

/**
 * An API v2 table whose view lives in its URL parameters, and in browser storage when its route spreads
 * `tableViewRouteOptions`. A stored or shared view that cannot be restored shows `RestoredViewIssue`.
 * Requires a nuqs adapter.
 */
export function usePersistedApiV2TableList<
  TDocument extends Record<string, unknown>,
  TEntry extends ApiV2CollectionResourceOf<TEntry>,
  const TId extends FieldName<TDocument> = FieldName<TDocument>,
  const TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TSchema extends ApiV2DocumentSchema<TDocument> = ApiV2DocumentSchema<TDocument>,
  const P extends ApiV2CollectionProjection<TDocument> = "visible",
>(
  options: UsePersistedApiV2TableListOptions<TDocument, TEntry, TId, TTitle, TSchema, P>,
): UseApiV2TableListResult<TDocument, ApiV2Row<TDocument, TId, TTitle, P>, ApiV2FilterResourceOf<TEntry>> {
  return useApiV2TableListFromStore(options, useUrlTableView(options.persistence), options.persistence);
}
