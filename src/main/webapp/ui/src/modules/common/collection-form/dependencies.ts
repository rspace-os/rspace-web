import type { FieldDependency, FieldName, OptionsDependency, SelectOption } from "@/modules/common/collection/config";

type DependencyKeys<TDocument> = readonly FieldName<TDocument>[];

/**
 * A field, section or row condition that reads only `keys`. Each key subscribes on its own, so the
 * condition re-runs when one of them changes and not for other edits. `when` must read form values
 * from `data` (and a field's own `value`) only: any other read is not subscribed. Groups get no `value`.
 */
export function dependsOn<TDocument, const K extends DependencyKeys<TDocument>>(
  keys: K,
  when: (context: { data: Partial<Pick<TDocument, K[number]>>; value?: TDocument[FieldName<TDocument>] }) => boolean,
): FieldDependency<TDocument> {
  return { keys, when };
}

/** Disables select options from the values of `keys` only, with the same rules as `dependsOn`. */
export function optionsDependOn<TDocument, const K extends DependencyKeys<TDocument>>(
  keys: K,
  test: (option: SelectOption, data: Partial<Pick<TDocument, K[number]>>) => boolean,
): OptionsDependency<TDocument> {
  return { keys, test };
}
