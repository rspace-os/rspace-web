import type { ResolvedCollectionConfig, ResolvedFieldConfig } from "@/modules/common/collection/config";
import {
  formatRelationshipValues,
  parseRelationshipValues,
} from "@/modules/common/relationship-picker/relationshipValues";
import { type RelationshipSource, relationshipSourceForPicker } from "@/modules/common/relationship-picker/sources";
import { tableListRelationshipSources } from "../relationshipSources";
import type { FilterExpression } from "../types";

/** The source whose picker enters a field's filter values, and whose identity rule those values follow. */
export function identitySourceFor<TDocument>(
  field: ResolvedFieldConfig<TDocument>,
  sources: Readonly<Record<string, RelationshipSource>>,
): RelationshipSource | undefined {
  if (field.filterPicker) {
    return relationshipSourceForPicker(field.filterPicker, sources);
  }
  return field.type === "relationship" ? sources[field.relationTo] : undefined;
}

/**
 * The expression with each picker value list read as the picker writes it: trimmed, without empty items, and with
 * aliases of one entity collapsed. A list left empty is kept as read, so request validation still reports it.
 */
export function normalizeRelationshipFilterValues<TDocument>(
  expression: FilterExpression<TDocument>,
  config: Pick<ResolvedCollectionConfig<TDocument>, "fields" | "relationshipSources">,
): FilterExpression<TDocument> {
  if (expression.kind !== "comparison") {
    return {
      kind: expression.kind,
      children: expression.children.map((child) => normalizeRelationshipFilterValues(child, config)),
    };
  }
  const { operator, value } = expression;
  if (operator !== "in" && operator !== "notIn") return expression;
  if (!Array.isArray(value) || !value.every((item): item is string => typeof item === "string")) return expression;
  const field = config.fields.find((candidate) => candidate.name === expression.field);
  const source = field && identitySourceFor(field, tableListRelationshipSources(config.relationshipSources));
  if (!source) return expression;
  const values = parseRelationshipValues(formatRelationshipValues(value), [source]);
  return values.length === 0 ? expression : { ...expression, value: [...values] };
}
