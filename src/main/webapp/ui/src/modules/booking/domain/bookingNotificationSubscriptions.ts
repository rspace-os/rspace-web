import { useQueryClient } from "@tanstack/react-query";
import {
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
      onSuccess: (data) => queryClient.setQueryData(getGetMyBookingNotificationPreferencesQueryKey(), data),
    },
  });
}
