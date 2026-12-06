import type { ApiV2CollectionParams } from "@/modules/common/api/v2/apiV2Resources";
import type { ApiV2FilterResource, RsqlWhere } from "@/modules/common/api/v2/apiV2Where";
import type { FieldName, ResolvedCollectionConfig, SearchSelector } from "@/modules/common/collection/config";
import type { RelationshipFilterPicker } from "@/modules/common/collection/relationshipFilterPicker";
import { isRuntimeFieldInNamespace } from "@/modules/common/collection/utils";
import { type RelationshipSource, relationshipSourceForPicker } from "@/modules/common/relationship-picker/sources";
import { tableListRelationshipSources } from "../relationshipSources";
import type { CollectionQueryState, FilterExpression } from "../types";
import { RuntimeFieldProjectionLimitError } from "../utils/errors";
import { allOf } from "../utils/expressions";
import { serializeSorting } from "../utils/queryString";
import { isGlobalIdSelector } from "./filterFields";
import type { ApiV2CollectionMetadata } from "./metadata";
import { serializeRsql } from "./serializeRsql";

function compatiblePickerSource<TDocument>(
  config: ResolvedCollectionConfig<TDocument>,
  picker: RelationshipFilterPicker,
): RelationshipSource | undefined {
  return relationshipSourceForPicker(picker, tableListRelationshipSources(config.relationshipSources));
}

function ownedPickerValue(value: string, source: RelationshipSource): string | null {
  if (!source.normalizeValue) return source.ownsValue(value) ? value : null;
  const normalized = source.normalizeValue(value);
  return normalized !== null && source.ownsValue(normalized) ? normalized : null;
}

class InvalidPickerValueError extends Error {}

function normalizePickerValue(value: unknown, source: RelationshipSource, field: string): string {
  if (typeof value !== "string") {
    throw new InvalidPickerValueError(`Relationship filter value must be a string: ${field}`);
  }
  const normalized = ownedPickerValue(value, source);
  if (normalized === null || normalized === "") {
    throw new InvalidPickerValueError(`Invalid relationship filter value: ${field}`);
  }
  return normalized;
}

function normalizePickerExpression<TDocument>(
  expression: FilterExpression<TDocument>,
  config: ResolvedCollectionConfig<TDocument>,
  metadata: Pick<ApiV2CollectionMetadata<TDocument>, "filtering">,
  depth = 1,
): FilterExpression<TDocument> {
  if (expression.kind !== "comparison") {
    // The server counts logical groups, not the comparisons inside them.
    if (depth > metadata.filtering.limits.maximumNesting) throw new Error("Filter nesting limit exceeded");
    return {
      kind: expression.kind,
      children: expression.children.map((child) => normalizePickerExpression(child, config, metadata, depth + 1)),
    };
  }
  if (expression.operator === "exists") return expression;
  const picker = metadata.filtering.selectors[String(expression.field)]?.picker;
  if (!picker) return expression;
  const source = compatiblePickerSource(config, picker);
  // An unavailable or mismatched source keeps the existing typed filter path usable.
  if (!source) return expression;
  if (expression.operator === "in" || expression.operator === "notIn") {
    return {
      ...expression,
      value: Array.isArray(expression.value)
        ? expression.value.map((value) => normalizePickerValue(value, source, String(expression.field)))
        : expression.value,
    };
  }
  if (expression.operator !== "equals" && expression.operator !== "notEquals") return expression;
  return {
    ...expression,
    value: normalizePickerValue(expression.value, source, String(expression.field)),
  };
}

/**
 * The canonical global ID a search term names, through the registered source of the relationship's picker. A
 * relationship without a picker, or whose source has no canonical form, adds no identity clause.
 */
function searchGlobalId<TDocument>(
  config: ResolvedCollectionConfig<TDocument>,
  metadata: ApiV2CollectionMetadata<TDocument>,
  relationship: string,
  value: string,
): string | null {
  const picker = metadata.filtering.selectors[relationship]?.picker;
  const source = picker ? compatiblePickerSource(config, picker) : undefined;
  return source?.normalizeValue ? ownedPickerValue(value, source) : null;
}

function searchExpression<TDocument>(
  config: ResolvedCollectionConfig<TDocument>,
  metadata: ApiV2CollectionMetadata<TDocument>,
  search: string,
): FilterExpression<TDocument> | null {
  const value = search.trim();
  const fields = config.listSearchableFields ?? [];
  if (value === "" || fields.length === 0) return null;
  const children: FilterExpression<TDocument>[] = [];
  for (const field of fields) {
    const selector = String(field);
    if (!isGlobalIdSelector(selector)) {
      children.push({ kind: "comparison", field, operator: "contains", value });
      continue;
    }
    const relationship = selector.slice(0, selector.lastIndexOf(".")) as SearchSelector<TDocument>;
    const globalId = searchGlobalId(config, metadata, String(relationship), value);
    if (globalId === null) continue;
    children.push({ kind: "comparison", field: relationship, operator: "equals", value: globalId });
  }
  if (children.length === 0) return null;
  return children.length === 1 ? children[0] : { kind: "or", children };
}

/**
 * The fields one request selects. The response carries these fields only, so the adapter validates
 * the response against these fields and no others.
 */
export function selectedFields<TDocument>(
  state: CollectionQueryState<TDocument>,
  config: ResolvedCollectionConfig<TDocument>,
  virtualFields: ReadonlySet<FieldName<TDocument>>,
  projectableFields: ReadonlySet<FieldName<TDocument>>,
): readonly FieldName<TDocument>[] {
  const fields = new Set<FieldName<TDocument>>([config.idField, config.useAsTitle]);
  const byName = new Map(config.fields.map((field) => [field.name, field]));
  for (const name of state.visibleFields) {
    if (virtualFields.has(name)) {
      const list = byName.get(name)?.list;
      if (list) for (const dependency of list.dependencies ?? []) fields.add(dependency);
    } else {
      fields.add(name);
    }
  }
  for (const name of [...fields]) {
    const field = byName.get(name);
    const list = field?.list;
    if (list) for (const dependency of list.dependencies ?? []) fields.add(dependency);
  }
  const selected = config.fields.map((field) => field.name).filter((name) => fields.has(name));
  for (const name of state.visibleFields) {
    if (fields.has(name) && !byName.has(name) && !virtualFields.has(name) && projectableFields.has(name)) {
      selected.push(name);
    }
  }
  return selected;
}

export function collectionQueryParams<TDocument, R extends ApiV2FilterResource = never>(
  state: CollectionQueryState<TDocument>,
  config: ResolvedCollectionConfig<TDocument>,
  metadata: ApiV2CollectionMetadata<TDocument>,
  virtualFields: ReadonlySet<FieldName<TDocument>>,
  projectableFields: ReadonlySet<FieldName<TDocument>>,
  runtime: {
    projection: readonly string[];
    selectors: ApiV2CollectionMetadata<TDocument>["filtering"]["selectors"];
  },
): ApiV2CollectionParams<R> {
  const runtimeProjection = runtime.projection;
  if (state.page.pageIndex < 0) throw new Error("Page index must not be negative");
  if (state.page.pageSize <= 0 || state.page.pageSize > metadata.pagination.maximumLimit) {
    throw new Error(`Page size must be between 1 and ${metadata.pagination.maximumLimit}`);
  }
  if (state.sorting.length > metadata.sorting.maximumFields) throw new Error("Sort field limit exceeded");

  const allowedSorts = new Set(metadata.sorting.fields);
  for (const rule of state.sorting) {
    if (!allowedSorts.has(rule.field)) throw new Error(`Field is not sortable: ${rule.field}`);
  }

  const params: ApiV2CollectionParams<R> = { page: state.page.pageIndex + 1, limit: state.page.pageSize };
  const sort = serializeSorting(state.sorting);
  if (sort !== "") params.sort = sort;

  const search = searchExpression(config, metadata, state.filters.search);
  const filters = state.filters.expression
    ? normalizePickerExpression(state.filters.expression, config, metadata)
    : null;
  const expression = allOf([search, filters]);
  if (expression) {
    const where = serializeRsql(expression, runtime.selectors, metadata.filtering.limits);
    // serializeRsql validated the expression against this resource's published selectors and limits, which is what
    // `RsqlWhere<R>` stands for; a resource outside the registry takes a plain string.
    if (where !== "") params.where = where as RsqlWhere<R> & ApiV2CollectionParams<R>["where"];
  }

  for (const namespace of metadata.runtimeFields ?? []) {
    const selected = runtimeProjection.filter((name) => isRuntimeFieldInNamespace(name, namespace.namespace));
    if (selected.length > namespace.maximumProjections) {
      throw new RuntimeFieldProjectionLimitError(namespace.maximumProjections);
    }
  }
  params.fields = {
    [metadata.resourceName]: [
      ...selectedFields(state, config, virtualFields, projectableFields),
      ...runtimeProjection,
    ].join(","),
  };
  return params;
}
