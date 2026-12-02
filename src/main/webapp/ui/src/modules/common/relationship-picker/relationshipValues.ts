import { uniqBy } from "es-toolkit";
import type { RelationshipSource } from "./sources";

/**
 * The values in a comma-separated relationship value, trimmed, without empty items, and keeping the first of values
 * that name the same entity: the same owning source and the same value after that source normalises it.
 */
export function parseRelationshipValues(value: string, sources: readonly RelationshipSource[]): readonly string[] {
  return uniqueRelationshipValues(value.split(","), sources);
}

/** {@link parseRelationshipValues} for values already split, keeping each item whole even if it contains a comma. */
export function uniqueRelationshipValues(
  values: readonly string[],
  sources: readonly RelationshipSource[],
): readonly string[] {
  const items = values.map((item) => item.trim()).filter(Boolean);
  return uniqBy(items, (item) => {
    const owner = sources.find((candidate) => candidate.ownsValue(item));
    return JSON.stringify([owner?.id ?? "unknown", owner?.normalizeValue?.(item) ?? item]);
  });
}

/** The comma-separated relationship value the picker and the REST API v2 relationship filter use. */
export function formatRelationshipValues(values: readonly string[]): string {
  return values.join(",");
}
