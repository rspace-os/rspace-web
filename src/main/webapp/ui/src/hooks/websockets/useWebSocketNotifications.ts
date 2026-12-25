import { useEffect, useSyncExternalStore } from "react";
import {
  connectNotificationCounts,
  getNotificationCountsSnapshot,
  type NotificationCountsSnapshot,
  subscribeToNotificationCounts,
} from "./notificationCounts";

/**
 * The current user's notification and message counts, kept up to date over the page's shared
 * WebSocket connection, which this hook opens for the given user.
 */
export default function useWebSocketNotifications(userId: string): NotificationCountsSnapshot {
  useEffect(() => connectNotificationCounts(userId), [userId]);
  return useNotificationCounts();
}

/** The counts from the page's shared connection, without opening it. */
export function useNotificationCounts(): NotificationCountsSnapshot {
  return useSyncExternalStore(subscribeToNotificationCounts, getNotificationCountsSnapshot);
}
