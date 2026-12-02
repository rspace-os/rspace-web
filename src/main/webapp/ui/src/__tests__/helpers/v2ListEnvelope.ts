import type { ListMaintenances200 } from "@/modules/common/api/v2/generated/models/listMaintenances200";

/**
 * A REST API v2 list response around `docs`. `totals` adds `totalDocs`: the number of docs for `true`, or the given
 * count.
 */
export function v2ListEnvelope<T>(
  docs: T[],
  { limit = 1, page = 1, totals = false }: { limit?: number; page?: number; totals?: boolean | number } = {},
): Omit<ListMaintenances200, "docs"> & { docs: T[] } {
  return {
    docs,
    ...(totals === false ? {} : { totalDocs: totals === true ? docs.length : totals }),
    limit,
    page,
    hasNextPage: false,
  };
}
