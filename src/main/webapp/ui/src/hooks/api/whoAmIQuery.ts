import { queryOptions } from "@tanstack/react-query";
import type { PersonAttrs } from "@/stores/definitions/Person";
import { deploymentPropertyQueryClient } from "./deploymentPropertyQueryClient";

/*
 * The current user is read by several React islands on a page (the AppBar,
 * the toolbar's share dialog) and by Inventory's MobX PeopleStore, so the
 * result lives in the page-level deploymentPropertyQueryClient, which every
 * island shares, rather than in a per-island QueryClient. That client is
 * named for its first use; renaming it is left to a follow-up change.
 *
 * The fetcher is supplied by the caller because the React hook and the MobX
 * store authenticate differently. The entry is shared by key, so whichever
 * caller asks first makes the one request for the page.
 */
export const whoAmIQueryKey = ["rspace.whoami"] as const;

/*
 * Counts the identity changes announced on this page. A read that was already
 * in flight when one happened may carry the old identity, and invalidating a
 * query that has no data yet reuses that pending read, so the query function
 * repeats the request until no change happened while it was running.
 */
let identityGeneration = 0;

export function whoAmIQueryOptions(fetchAttrs: () => Promise<PersonAttrs>) {
  return queryOptions({
    queryKey: whoAmIQueryKey,
    queryFn: async () => {
      for (;;) {
        const startedAt = identityGeneration;
        const attrs = await fetchAttrs();
        if (startedAt === identityGeneration) return attrs;
      }
    },
    staleTime: Infinity,
    gcTime: Infinity,
    retry: false,
  });
}

/*
 * The profile page renames the user and changes their email without a page
 * load, announcing each change with these events. Rereading the user then
 * keeps the cached identity in step with the server.
 */
const IDENTITY_CHANGE_EVENTS = ["USER_RENAME", "USER_SET_EMAIL"] as const;

function invalidateWhoAmI(): void {
  identityGeneration++;
  void deploymentPropertyQueryClient.invalidateQueries({ queryKey: whoAmIQueryKey, exact: true });
}

let listening = false;

/**
 * Subscribes the page, once, to the profile events that change the current
 * user, so the shared whoami entry is refetched when either fires.
 */
export function ensureWhoAmIInvalidation(): void {
  if (listening) return;
  listening = true;
  for (const event of IDENTITY_CHANGE_EVENTS) window.addEventListener(event, invalidateWhoAmI);
}

/** For tests: removes the listeners added by `ensureWhoAmIInvalidation`. */
export function resetWhoAmIInvalidationForTests(): void {
  for (const event of IDENTITY_CHANGE_EVENTS) window.removeEventListener(event, invalidateWhoAmI);
  listening = false;
}
