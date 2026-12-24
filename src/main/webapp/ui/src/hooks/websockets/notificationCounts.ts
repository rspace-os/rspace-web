import { Client, type IMessage } from "@stomp/stompjs";
import SockJS from "sockjs-client";
import axios from "@/common/axios";

/**
 * One page-wide store for the current user's notification, message and special-message counts.
 *
 * Counts arrive over one STOMP subscription: the server pushes the current counts when the page
 * subscribes (including after a reconnect) and after every change. Until the first connection
 * completes and while the socket is down, a single fallback poller asks the server once a minute. Pages that used to poll (Workspace,
 * documents, notebooks) also enable a slow keep-alive so idle tabs stay logged in.
 *
 * Every counts update is also dispatched on `window` as {@link NOTIFICATION_COUNTS_EVENT}, which the
 * legacy notification scripts use to show special messages.
 */

export type NotificationCounts = {
  notificationCount: number;
  messageCount: number;
  specialMessageCount: number;
};

export type ConnectionStatus = "connecting" | "connected" | "error" | "disconnected";

export type NotificationCountsSnapshot = NotificationCounts & {
  connectionStatus: ConnectionStatus;
};

export const NOTIFICATION_COUNTS_EVENT = "rspace:notification-counts";
export const FALLBACK_POLL_INTERVAL_MS = 60 * 1000;
export const KEEP_ALIVE_INTERVAL_MS = 5 * 60 * 1000;
export const SUBSCRIBE_COUNTS_TIMEOUT_MS = 5 * 1000;
const POLL_URL = "/dashboard/ajax/poll";

const ZERO_COUNTS: NotificationCounts = {
  notificationCount: 0,
  messageCount: 0,
  specialMessageCount: 0,
};

let snapshot: NotificationCountsSnapshot = { ...ZERO_COUNTS, connectionStatus: "connecting" };
const listeners = new Set<() => void>();

let client: Client | null = null;
let connectedUserId: string | null = null;
// The user whose counts the snapshot holds.
let countsUserId: string | null = null;
let connectionUsers = 0;
// Incremented on every connect and disconnect, so a poll response sent before either can be ignored.
let connectionGeneration = 0;
// Incremented on every counts update, so a poll response older than a pushed update can be ignored.
let countsVersion = 0;
let fallbackTimer: ReturnType<typeof setInterval> | null = null;
let subscribeCountsTimer: ReturnType<typeof setTimeout> | null = null;

let keepAliveEnabled = false;
let keepAliveTimer: ReturnType<typeof setTimeout> | null = null;
// Loading the page refreshed the session.
let lastSessionRequestAt = Date.now();

function setSnapshot(next: NotificationCountsSnapshot) {
  snapshot = next;
  for (const listener of listeners) listener();
}

function setConnectionStatus(connectionStatus: ConnectionStatus) {
  if (snapshot.connectionStatus !== connectionStatus) {
    setSnapshot({ ...snapshot, connectionStatus });
  }
}

function parseCounts(value: unknown): NotificationCounts | null {
  if (typeof value !== "object" || value === null) return null;
  const { notificationCount, messageCount, specialMessageCount } = value as Record<string, unknown>;
  if (
    typeof notificationCount !== "number" ||
    typeof messageCount !== "number" ||
    typeof specialMessageCount !== "number"
  ) {
    return null;
  }
  return { notificationCount, messageCount, specialMessageCount };
}

function receiveCounts(counts: NotificationCounts) {
  countsVersion++;
  clearSubscribeCountsTimer();
  setSnapshot({ ...counts, connectionStatus: snapshot.connectionStatus });
  window.dispatchEvent(new CustomEvent<NotificationCounts>(NOTIFICATION_COUNTS_EVENT, { detail: counts }));
}

function handleMessage(message: IMessage) {
  try {
    const counts = parseCounts(JSON.parse(message.body));
    if (counts) receiveCounts(counts);
  } catch (e) {
    console.warn("Ignoring a malformed notification counts message", e);
  }
}

function getPoll() {
  lastSessionRequestAt = Date.now();
  return axios.get<{ data: unknown }>(POLL_URL);
}

async function pollCounts({ whileConnected }: { whileConnected: boolean }) {
  const generation = connectionGeneration;
  const version = countsVersion;
  try {
    const response = await getPoll();
    if (generation !== connectionGeneration || version !== countsVersion) return;
    if (!whileConnected && snapshot.connectionStatus === "connected") return;
    const counts = parseCounts(response.data?.data);
    if (counts) receiveCounts(counts);
  } catch (e) {
    console.warn("Could not fetch notification counts", e);
  }
}

function startFallbackPoller() {
  if (fallbackTimer !== null) return;
  fallbackTimer = setInterval(() => {
    if (document.visibilityState === "hidden") return;
    void pollCounts({ whileConnected: false });
  }, FALLBACK_POLL_INTERVAL_MS);
}

function stopFallbackPoller() {
  if (fallbackTimer === null) return;
  clearInterval(fallbackTimer);
  fallbackTimer = null;
}

function clearSubscribeCountsTimer() {
  if (subscribeCountsTimer === null) return;
  clearTimeout(subscribeCountsTimer);
  subscribeCountsTimer = null;
}

/**
 * Spring may hand the counts it sends on subscribe to the broker before the subscription is
 * registered, and then they are lost. If no counts arrive soon after connecting, ask once.
 */
function startSubscribeCountsTimer() {
  clearSubscribeCountsTimer();
  subscribeCountsTimer = setTimeout(() => {
    subscribeCountsTimer = null;
    void pollCounts({ whileConnected: true });
  }, SUBSCRIBE_COUNTS_TIMEOUT_MS);
}

function scheduleKeepAlive() {
  if (keepAliveTimer !== null) clearTimeout(keepAliveTimer);
  const delay = Math.max(0, lastSessionRequestAt + KEEP_ALIVE_INTERVAL_MS - Date.now());
  keepAliveTimer = setTimeout(() => {
    keepAliveTimer = null;
    if (Date.now() - lastSessionRequestAt >= KEEP_ALIVE_INTERVAL_MS) {
      // Only the request matters: an expired session or an unexpected reply is left for the next user action.
      getPoll().catch(() => {});
    }
    scheduleKeepAlive();
  }, delay);
}

/**
 * Keeps the HTTP session alive for as long as the page is open, with one request every five
 * minutes unless another session-refreshing request went out in that time. Calling it again has
 * no further effect.
 */
export function enableSessionKeepAlive(): void {
  if (keepAliveEnabled) return;
  keepAliveEnabled = true;
  scheduleKeepAlive();
}

/**
 * Starts receiving counts for the given user. Callers share one connection; the returned function
 * releases this caller's use of it.
 */
export function connectNotificationCounts(userId: string): () => void {
  connectionUsers++;
  if (client === null || connectedUserId !== userId) {
    disconnect();
    connectedUserId = userId;
    if (countsUserId !== userId) {
      countsUserId = userId;
      countsVersion++;
      setSnapshot({ ...ZERO_COUNTS, connectionStatus: snapshot.connectionStatus });
    }
    const newClient = new Client({
      // A SockJS instance cannot be reopened, so every connection attempt needs a new one.
      webSocketFactory: () => new SockJS("/ws"),
      debug: () => {},
      reconnectDelay: 5000,
      heartbeatIncoming: 4000,
      heartbeatOutgoing: 4000,
    });
    newClient.onConnect = () => {
      connectionGeneration++;
      const generation = connectionGeneration;
      stopFallbackPoller();
      setConnectionStatus("connected");
      // The server replies to the subscription with the current counts.
      newClient.subscribe(`/topic/notifications/${userId}`, (message) => {
        // A frame for an earlier connection or a replaced client can arrive late.
        if (client !== newClient || generation !== connectionGeneration) return;
        handleMessage(message);
      });
      startSubscribeCountsTimer();
    };
    newClient.onStompError = (frame) => {
      console.error("STOMP error occurred:", frame);
      clearSubscribeCountsTimer();
      setConnectionStatus("error");
      startFallbackPoller();
    };
    newClient.onWebSocketClose = () => {
      clearSubscribeCountsTimer();
      setConnectionStatus("disconnected");
      startFallbackPoller();
    };
    client = newClient;
    setConnectionStatus("connecting");
    newClient.activate();
    // A transport that opens but never completes the STOMP handshake neither connects nor closes.
    startFallbackPoller();
  }
  let released = false;
  return () => {
    if (released) return;
    released = true;
    connectionUsers--;
    if (connectionUsers === 0) disconnect();
  };
}

function disconnect() {
  stopFallbackPoller();
  clearSubscribeCountsTimer();
  connectionGeneration++;
  if (client !== null) {
    const oldClient = client;
    client = null;
    connectedUserId = null;
    // A client being deactivated can still connect or fail; it must not touch the store.
    oldClient.onConnect = () => {};
    oldClient.onStompError = () => {};
    oldClient.onWebSocketClose = () => {};
    void oldClient.deactivate();
    setConnectionStatus("disconnected");
  }
}

export function subscribeToNotificationCounts(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function getNotificationCountsSnapshot(): NotificationCountsSnapshot {
  return snapshot;
}

/** Restores the initial state; for tests only. */
export function resetNotificationCountsForTests(): void {
  listeners.clear();
  disconnect();
  connectionUsers = 0;
  connectionGeneration = 0;
  countsVersion = 0;
  countsUserId = null;
  if (keepAliveTimer !== null) clearTimeout(keepAliveTimer);
  keepAliveTimer = null;
  keepAliveEnabled = false;
  lastSessionRequestAt = Date.now();
  snapshot = { ...ZERO_COUNTS, connectionStatus: "connecting" };
}
