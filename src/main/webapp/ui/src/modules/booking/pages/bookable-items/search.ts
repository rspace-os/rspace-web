import type { QueryClient } from "@tanstack/react-query";
import { bookingFormSearch } from "../bookingFormSearch";
import { ensureBookingConfigurationByTarget } from "./bookingConfigurationApi";
import { type BookableItemTab, isBookableItemTab } from "./useLoadedBookableItemPageActions";

export function addBookableItemSearch(search: Record<string, unknown>): { target?: string } {
  const { target } = bookingFormSearch(search);
  return target === undefined ? {} : { target };
}

export function bookableItemSearch(search: Record<string, unknown>): { edit?: boolean } {
  return search.edit === true || search.edit === "true" ? { edit: true } : {};
}

/** Path params of the bookable item page; an unknown tab reads as absent, so the page shows its default tab. */
export const bookableItemParams = {
  parse: ({ globalId, tab }: { globalId: string; tab?: string }) => ({
    globalId,
    tab: isBookableItemTab(tab) ? tab : undefined,
  }),
  stringify: ({ globalId, tab }: { globalId: string; tab?: BookableItemTab }) => ({ globalId, tab }),
};

/**
 * Whether the viewer may not see the requested tab. A failed read keeps the tab, so the page shows its own error
 * state.
 */
export async function isBookableItemTabHidden(
  queryClient: QueryClient,
  globalId: string,
  tab: BookableItemTab | undefined,
): Promise<boolean> {
  if (tab !== "audit" && tab !== "access") return false;
  const configuration = await ensureBookingConfigurationByTarget(queryClient, globalId).catch(() => null);
  const capabilities = configuration?.capabilities;
  if (!capabilities) return false;
  return !(tab === "audit" ? capabilities.canViewAudit : capabilities.canViewAccess);
}
