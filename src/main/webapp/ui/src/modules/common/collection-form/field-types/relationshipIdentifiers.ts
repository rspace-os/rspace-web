import * as v from "valibot";

const identifierSchema = v.union([v.string(), v.number()]);
const globalIdSchema = v.object({ globalId: v.string() });
const valueSchema = v.object({ value: identifierSchema });
const nestedIdSchema = v.object({ value: v.object({ id: identifierSchema }) });

/**
 * The identifiers a relationship value carries, in `[globalId, value]` order. Each member is read on its
 * own, so a malformed sibling never drops a valid one.
 */
export function relationshipIdentifiers(value: unknown): readonly (string | number)[] {
  const scalar = v.safeParse(identifierSchema, value);
  if (scalar.success) return [scalar.output];

  const identifiers: (string | number)[] = [];
  const globalId = v.safeParse(globalIdSchema, value);
  if (globalId.success) identifiers.push(globalId.output.globalId);
  const direct = v.safeParse(valueSchema, value);
  if (direct.success) {
    identifiers.push(direct.output.value);
  } else {
    const nested = v.safeParse(nestedIdSchema, value);
    if (nested.success) identifiers.push(nested.output.value.id);
  }
  return identifiers;
}
