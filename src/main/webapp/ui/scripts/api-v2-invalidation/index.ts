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
 * Orval's `mutationInvalidates`. In tags-split mode Orval sets `file` on targets in another tag's file. Orval only
 * warns about unknown operation names; these rules throw. They also throw for a target with fewer params than its
 * query's path parameters: Orval reads only inline path parameters there, and this spec declares them by reference.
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
        const query = queries.find((candidate) => candidate.queryKeys.includes(target.query));
        if (!query) throw new Error(`Unknown query: ${target.query}`);
        if ((target.params?.length ?? 0) < query.pathParams.length)
          throw new Error(`Query ${target.query} needs params for ${query.pathParams.join(", ")}`);
        merged.set(JSON.stringify([target.query, target.params ?? []]), target);
      }
      return { onMutations: [mutation.operationName], invalidates: [...merged.values()] };
    });
  };
}
