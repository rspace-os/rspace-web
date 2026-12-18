import type * as generated from "./generated/index.ts";

/** An OpenAPI operation ID, as the name of its generated client function. */
export type ApiV2OperationId = keyof typeof generated & string;

/** Queries of other resources that a mutation makes stale; Orval invalidates same-resource queries itself. */
export type CrossResourceInvalidationRule<TOperation extends string = ApiV2OperationId> = {
  onMutations: readonly TOperation[];
  invalidates: ReadonlyArray<{ query: TOperation; params?: readonly string[] }>;
};

/** Rules that belong to no feature; features keep theirs beside their own code. */
export const crossResourceInvalidation: readonly CrossResourceInvalidationRule[] = [];
