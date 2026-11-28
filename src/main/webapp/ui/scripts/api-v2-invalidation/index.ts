import type { MutationInvalidatesFn, OpenApiDocument } from "orval";
import type { crossResourceInvalidation } from "../../src/modules/common/api/v2/crossResourceInvalidation";
import { operationsOf } from "../api-v2-valibot/openapi.ts";

interface InvalidationTarget {
  query: string;
  params?: string[];
}
export function getOperations(document: OpenApiDocument) {
  return Object.entries(document.paths ?? {}).flatMap(([path, item]) =>
    operationsOf(item).map(([method, operation]) => {
      const { operationId } = operation;
      if (!operationId) throw new Error(`Missing operationId: ${method} ${path}`);
      return { ...operation, operationId, path, method };
    }),
  );
}
const resourceOf = (path: string) => path.replace(/^\/api\/v2\//, "").split("/")[0];

/**
 * Orval's `mutationInvalidates` for its generated mutations and queries. In tags-split mode Orval sets `file` on
 * targets in another tag's file. Orval only warns about unknown operation names; these rules throw. A query that is
 * both inferred and named by a cross-resource rule is invalidated once, keeping the inferred path parameters: without
 * them an `{id}` query key would not match any cached query.
 */
export function buildInvalidationRules(cross: typeof crossResourceInvalidation = []): MutationInvalidatesFn {
  return ({ mutations, queries }) => {
    for (const rule of cross) {
      for (const name of rule.onMutations) {
        if (!mutations.some((operation) => operation.operationName === name))
          throw new Error(`Unknown mutation: ${name}`);
      }
    }
    return mutations.map((mutation) => {
      const resource = resourceOf(mutation.path);
      const root = `/api/v2/${resource}`;
      const targets: InvalidationTarget[] = queries
        .filter(
          (query) =>
            resourceOf(query.path) === resource &&
            (query.path === root ||
              query.path === `${root}/count` ||
              (mutation.path.includes("{id}") &&
                ["", "/access", "/audit"].some((suffix) => query.path === `${root}/{id}${suffix}`))),
        )
        .map((query) => ({
          query: query.operationName,
          ...(query.path.includes("{id}") ? { params: ["id"] } : {}),
        }));
      for (const rule of cross) {
        if (rule.onMutations.includes(mutation.operationName)) {
          targets.push(
            ...rule.invalidates.map((target) => ({
              query: target.query,
              ...(target.params ? { params: [...target.params] } : {}),
            })),
          );
        }
      }
      const merged = new Map<string, InvalidationTarget>();
      for (const target of targets) {
        if (!queries.some((query) => query.queryKeys.includes(target.query)))
          throw new Error(`Unknown query: ${target.query}`);
        if (!merged.get(target.query)?.params) merged.set(target.query, target);
      }
      return { onMutations: [mutation.operationName], invalidates: [...merged.values()] };
    });
  };
}
