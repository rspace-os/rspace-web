import { type QueryClient, useQueryClient } from "@tanstack/react-query";
import {
  getGetMyBookingNotificationSubscriptionQueryKey,
  getGetMyBookingNotificationSubscriptionSuspenseQueryOptions,
  getMyBookingNotificationSubscription,
  replaceMyBookingNotificationSubscription,
} from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import {
  getGetMyBookingNotificationPreferencesQueryKey,
  getGetMyBookingNotificationPreferencesSuspenseQueryOptions,
  useReplaceMyBookingNotificationPreferences,
} from "@/modules/common/api/v2/generated/users/users";

export function bookingNotificationPreferencesQuery() {
  return getGetMyBookingNotificationPreferencesSuspenseQueryOptions();
}
export function bookingNotificationSubscriptionQuery(configurationId: number) {
  return getGetMyBookingNotificationSubscriptionSuspenseQueryOptions(configurationId);
}
export async function fetchBookingNotificationSubscription(configurationId: number, signal?: AbortSignal) {
  return getMyBookingNotificationSubscription(configurationId, { signal });
}
export async function replaceBookingNotificationSubscription(configurationId: number, enabled: boolean, etag: string) {
  return replaceMyBookingNotificationSubscription(configurationId, { enabled }, { "If-Match": etag });
}
export function useReplaceBookingNotificationPreferences() {
  const queryClient = useQueryClient();
  return useReplaceMyBookingNotificationPreferences({
    mutation: {
      onSuccess: (data) => {
        queryClient.setQueryData(getGetMyBookingNotificationPreferencesQueryKey(), data);
        void invalidateBookingNotificationSubscriptions(queryClient);
      },
    },
  });
}

/** Refreshes every cached read of the item notification-subscription operation. */
export async function invalidateBookingNotificationSubscriptions(queryClient: QueryClient): Promise<void> {
  const marker = 2026110731;
  const template = getGetMyBookingNotificationSubscriptionQueryKey(marker)[0];
  const pattern = new RegExp(
    `^${template
      .split(String(marker))
      .map((part) => part.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"))
      .join("\\d+")}$`,
  );
  await queryClient.invalidateQueries({
    predicate: ({ queryKey }) => typeof queryKey[0] === "string" && pattern.test(queryKey[0]),
  });
}
