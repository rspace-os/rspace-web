import { escapeRegExp } from "es-toolkit";
import type { RelationshipFilterPicker } from "@/modules/common/collection/relationshipFilterPicker";
import type { RelationshipOption } from "@/modules/common/relationship-picker/types";

/**
 * What the picker owns and this layer cannot supply: the wording, because this layer has no i18n of
 * its own, and the density, because only the picker knows how much width it has.
 */
export type RelationshipOptionContext = {
  /** Renders each option on one line, for a picker in a narrow control such as a filter row. */
  compact?: boolean;
  unavailableLabel?: (value: string) => string;
  /** Generic, non-sensitive restore failure message for saved values. */
  failedLabel?: (value: string) => string;
};

export type RelationshipSource = {
  /** Stable source identity, also used to partition query caches. */
  id: string;
  /** Global-ID prefix owned by this resource, used to recognize a pasted global ID. */
  globalIdPrefix?: string;
  /** Converts a source-owned value to its canonical form, or rejects it when it is malformed. */
  normalizeValue?: (value: string) => string | null;
  /** Searches this source. The source owns its URL, scope, and query encoding. */
  search: (term: string, signal: AbortSignal) => Promise<readonly unknown[]>;
  /**
   * Resolves canonical source values in bounded batches. Return documents keyed by canonical value;
   * omitted keys and null values both mean the value is unavailable. Keep batchSize at or below 100.
   */
  resolveMany?: (values: readonly string[], signal: AbortSignal) => Promise<Readonly<Record<string, unknown | null>>>;
  /** Searches an empty term too, so its options can be browsed before typing; `search` then receives `""`. */
  browsable?: boolean;
  /** The shortest non-empty term this source searches; the picker does not send it a shorter one. */
  minimumSearchLength?: number;
  /** How long to wait after typing before searching; the picker waits for the longest among its sources. */
  searchDebounceMs?: number;
  /** Maximum values passed to resolveMany, capped at 100 by the picker. */
  batchSize?: number;
  ownsValue: (value: string) => boolean;
  /** Validates one source document and renders it as a selectable option. */
  toOption: (document: unknown, context: RelationshipOptionContext) => RelationshipOption;
};

export type RelationshipOptionWithSource = RelationshipOption & {
  sourceId: string;
  /** Safe state when a saved value could not be restored; the original value remains in `value`. */
  restoreStatus?: "loading" | "missing" | "failed" | "invalid" | "unknown" | "unresolved";
};

/** Returns a non-zero JavaScript-safe database ID from a resource global ID. */
export function databaseIdFromGlobalId(value: string, prefix: string): number | null {
  const escapedPrefix = escapeRegExp(prefix);
  const match = new RegExp(`^${escapedPrefix}(-?\\d+)$`, "i").exec(value.trim());
  if (!match) return null;
  const id = Number(match[1]);
  return Number.isSafeInteger(id) && id !== 0 ? id : null;
}

/** The numeric ID inside a global ID, or null when the prefix belongs to another resource. */
export function databaseId(source: RelationshipSource, globalId: string): number | null {
  return source.globalIdPrefix === undefined ? null : databaseIdFromGlobalId(globalId, source.globalIdPrefix);
}

/** The canonical form of a source-owned value, or null when the source rejects it as malformed. */
export function canonicalValue(source: RelationshipSource, value: string): string | null {
  return source.normalizeValue === undefined ? value : source.normalizeValue(value);
}

export function relationshipSourceForPicker(
  picker: RelationshipFilterPicker,
  sources: Readonly<Record<string, RelationshipSource>>,
): RelationshipSource | undefined {
  const source = sources[picker.resource];
  return source?.globalIdPrefix === picker.globalIdPrefix ? source : undefined;
}
