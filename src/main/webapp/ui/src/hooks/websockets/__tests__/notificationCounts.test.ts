import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import {
  connectNotificationCounts,
  enableSessionKeepAlive,
  FALLBACK_POLL_INTERVAL_MS,
  getNotificationCountsSnapshot,
  KEEP_ALIVE_INTERVAL_MS,
  NOTIFICATION_COUNTS_EVENT,
  type NotificationCounts,
  resetNotificationCountsForTests,
  SUBSCRIBE_COUNTS_TIMEOUT_MS,
} from "../notificationCounts";
import { FakeSockJS, FakeStompClient } from "./fakeStomp";

vi.mock("@stomp/stompjs", async () => ({ Client: (await import("./fakeStomp")).FakeStompClient }));
vi.mock("sockjs-client", async () => ({ default: (await import("./fakeStomp")).FakeSockJS }));

const PUSHED: NotificationCounts = { notificationCount: 2, messageCount: 1, specialMessageCount: 0 };
const POLLED: NotificationCounts = { notificationCount: 7, messageCount: 7, specialMessageCount: 7 };

let pollRequests = 0;
let pollReply: () => Promise<Response> | Response;

function counts() {
  const { notificationCount, messageCount, specialMessageCount } = getNotificationCountsSnapshot();
  return { notificationCount, messageCount, specialMessageCount };
}

function onlyClient(): FakeStompClient {
  expect(FakeStompClient.instances).toHaveLength(1);
  return FakeStompClient.instances[0];
}

const ZERO: NotificationCounts = { notificationCount: 0, messageCount: 0, specialMessageCount: 0 };

/** Holds poll replies until the test answers them. */
function holdPollReplies(): () => void {
  let answer = () => {};
  pollReply = () =>
    new Promise((resolve) => {
      answer = () => resolve(HttpResponse.json({ data: POLLED, error: null }));
    });
  return () => answer();
}

/** Connects and delivers the counts the server sends on subscribe. */
function connectWithCounts(client: FakeStompClient) {
  client.connect();
  client.push(PUSHED);
}

function hideTab() {
  vi.spyOn(document, "visibilityState", "get").mockReturnValue("hidden");
}

beforeEach(() => {
  vi.useFakeTimers();
  resetNotificationCountsForTests();
  FakeStompClient.instances = [];
  FakeSockJS.instances = 0;
  pollRequests = 0;
  pollReply = () => HttpResponse.json({ data: POLLED, error: null });
  server.use(
    http.get("/dashboard/ajax/poll", () => {
      pollRequests++;
      return pollReply();
    }),
  );
});

afterEach(() => {
  resetNotificationCountsForTests();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("notification counts store", () => {
  it("takes counts from the socket and passes them to legacy scripts", () => {
    const events: Array<NotificationCounts> = [];
    const listener = (event: Event) => events.push((event as CustomEvent<NotificationCounts>).detail);
    window.addEventListener(NOTIFICATION_COUNTS_EVENT, listener);
    connectNotificationCounts("7");
    const client = onlyClient();

    client.connect();
    client.push(PUSHED);

    expect(client.subscriptions.map((s) => s.destination)).toEqual(["/topic/notifications/7"]);
    expect(counts()).toEqual(PUSHED);
    expect(getNotificationCountsSnapshot().connectionStatus).toBe("connected");
    expect(events).toEqual([PUSHED]);
    window.removeEventListener(NOTIFICATION_COUNTS_EVENT, listener);
  });

  it("shares one connection and subscription between callers", () => {
    const releaseAppBar = connectNotificationCounts("7");
    const releaseOther = connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();

    releaseAppBar();

    expect(client.subscriptions).toHaveLength(1);
    expect(client.deactivate).not.toHaveBeenCalled();
    releaseOther();
    expect(client.deactivate).toHaveBeenCalledOnce();
  });

  it("opens a new SockJS socket for every connection attempt", () => {
    connectNotificationCounts("7");
    const client = onlyClient();

    const first = client.config.webSocketFactory();
    const second = client.config.webSocketFactory();

    expect(first).not.toBe(second);
    expect(FakeSockJS.instances).toBe(2);
  });

  it("sends no count requests while connected", async () => {
    connectNotificationCounts("7");
    connectWithCounts(onlyClient());

    await vi.advanceTimersByTimeAsync(30 * 60 * 1000);

    expect(pollRequests).toBe(0);
  });

  it("polls with one fallback poller while the socket is down and stops on reconnect", async () => {
    connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();
    // The client retries every 5 s, so an outage closes the socket many times.
    client.drop();
    await vi.advanceTimersByTimeAsync(5000);
    client.drop();
    await vi.advanceTimersByTimeAsync(5000);
    client.drop();

    await vi.advanceTimersByTimeAsync(FALLBACK_POLL_INTERVAL_MS - 10_000);
    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(POLLED);
    await vi.advanceTimersByTimeAsync(FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(2);

    connectWithCounts(client);
    await vi.advanceTimersByTimeAsync(10 * FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(2);
  });

  it("pauses the fallback poller while the tab is hidden", async () => {
    connectNotificationCounts("7");
    onlyClient().drop();
    hideTab();

    await vi.advanceTimersByTimeAsync(3 * FALLBACK_POLL_INTERVAL_MS);

    expect(pollRequests).toBe(0);
  });

  it("subscribes again after a reconnect and takes the counts pushed then, once per push", () => {
    const events = vi.fn();
    window.addEventListener(NOTIFICATION_COUNTS_EVENT, events);
    connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();
    client.push({ notificationCount: 1, messageCount: 0, specialMessageCount: 0 });
    client.drop();

    client.connect();
    client.push(PUSHED);

    expect(client.subscriptions).toHaveLength(2);
    expect(counts()).toEqual(PUSHED);
    expect(events).toHaveBeenCalledTimes(2);
    window.removeEventListener(NOTIFICATION_COUNTS_EVENT, events);
  });

  it("ignores a late frame from an earlier connection of the same client", async () => {
    const events = vi.fn();
    connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();
    const staleCallback = client.subscriptions[0].callback;
    client.drop();
    client.connect();
    window.addEventListener(NOTIFICATION_COUNTS_EVENT, events);

    staleCallback({ body: JSON.stringify(PUSHED) });

    expect(counts()).toEqual(ZERO);
    expect(events).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(SUBSCRIBE_COUNTS_TIMEOUT_MS);
    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(POLLED);
    window.removeEventListener(NOTIFICATION_COUNTS_EVENT, events);
  });

  it("clears the counts for a new user and ignores a late frame from the replaced client", async () => {
    const events = vi.fn();
    connectNotificationCounts("7");
    const oldClient = onlyClient();
    connectWithCounts(oldClient);
    const staleCallback = oldClient.subscriptions[0].callback;

    connectNotificationCounts("8");
    const newClient = FakeStompClient.instances[1];
    expect(counts()).toEqual(ZERO);
    newClient.connect();
    window.addEventListener(NOTIFICATION_COUNTS_EVENT, events);

    staleCallback({ body: JSON.stringify(PUSHED) });

    expect(counts()).toEqual(ZERO);
    expect(events).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(SUBSCRIBE_COUNTS_TIMEOUT_MS);
    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(POLLED);
    window.removeEventListener(NOTIFICATION_COUNTS_EVENT, events);
  });

  it("polls while the first connection never completes and stops once it does", async () => {
    connectNotificationCounts("7");
    const client = onlyClient();

    await vi.advanceTimersByTimeAsync(FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(POLLED);

    connectWithCounts(client);
    await vi.advanceTimersByTimeAsync(10 * FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(PUSHED);
  });

  it("stops polling for a connection that never completed once the store is released", async () => {
    const release = connectNotificationCounts("7");

    release();
    await vi.advanceTimersByTimeAsync(3 * FALLBACK_POLL_INTERVAL_MS);

    expect(pollRequests).toBe(0);
  });

  it("ignores a fallback response that arrives after the socket reconnects", async () => {
    const answer = holdPollReplies();
    connectNotificationCounts("7");
    const client = onlyClient();
    client.drop();
    await vi.advanceTimersByTimeAsync(FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(1);

    client.connect();
    client.push(PUSHED);
    answer();
    await vi.advanceTimersByTimeAsync(0);

    expect(counts()).toEqual(PUSHED);
  });

  it("ignores a fallback response sent before a reconnect, even when the socket has dropped again", async () => {
    const answer = holdPollReplies();
    connectNotificationCounts("7");
    const client = onlyClient();
    client.drop();
    await vi.advanceTimersByTimeAsync(FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(1);

    client.connect();
    client.drop();
    answer();
    await vi.advanceTimersByTimeAsync(0);

    expect(counts()).toEqual(ZERO);
  });

  it("ignores a fallback response that arrives after the last caller releases the store", async () => {
    const answer = holdPollReplies();
    const events = vi.fn();
    window.addEventListener(NOTIFICATION_COUNTS_EVENT, events);
    const release = connectNotificationCounts("7");
    onlyClient().drop();
    await vi.advanceTimersByTimeAsync(FALLBACK_POLL_INTERVAL_MS);
    expect(pollRequests).toBe(1);

    release();
    answer();
    await vi.advanceTimersByTimeAsync(0);

    expect(counts()).toEqual(ZERO);
    expect(events).not.toHaveBeenCalled();
    window.removeEventListener(NOTIFICATION_COUNTS_EVENT, events);
  });

  it("asks once when the counts sent on subscribe do not arrive", async () => {
    connectNotificationCounts("7");
    onlyClient().connect();

    await vi.advanceTimersByTimeAsync(SUBSCRIBE_COUNTS_TIMEOUT_MS - 1);
    expect(pollRequests).toBe(0);
    await vi.advanceTimersByTimeAsync(1);
    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(POLLED);
    await vi.advanceTimersByTimeAsync(30 * 60 * 1000);
    expect(pollRequests).toBe(1);
  });

  it("keeps pushed counts over an older reply to the subscribe check", async () => {
    const answer = holdPollReplies();
    connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();
    await vi.advanceTimersByTimeAsync(SUBSCRIBE_COUNTS_TIMEOUT_MS);
    expect(pollRequests).toBe(1);

    client.push(PUSHED);
    answer();
    await vi.advanceTimersByTimeAsync(0);

    expect(counts()).toEqual(PUSHED);
  });

  it("does not run the subscribe check after the socket closes or the store is released", async () => {
    const release = connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();
    client.drop();
    await vi.advanceTimersByTimeAsync(SUBSCRIBE_COUNTS_TIMEOUT_MS);

    client.connect();
    release();
    await vi.advanceTimersByTimeAsync(SUBSCRIBE_COUNTS_TIMEOUT_MS);

    expect(pollRequests).toBe(0);
  });
});

describe("session keep-alive", () => {
  it("sends one request every five minutes while connected", async () => {
    connectNotificationCounts("7");
    connectWithCounts(onlyClient());
    enableSessionKeepAlive();
    enableSessionKeepAlive();

    await vi.advanceTimersByTimeAsync(KEEP_ALIVE_INTERVAL_MS - 1);
    expect(pollRequests).toBe(0);
    await vi.advanceTimersByTimeAsync(1);
    expect(pollRequests).toBe(1);
    await vi.advanceTimersByTimeAsync(KEEP_ALIVE_INTERVAL_MS);
    expect(pollRequests).toBe(2);
  });

  it.each([
    ["an invalid session", () => HttpResponse.json({ data: null, error: { errorMessages: ["invalid session"] } })],
    ["a login page", () => HttpResponse.html("<html><body>Log in</body></html>")],
  ])("ignores %s in the reply", async (_, reply) => {
    pollReply = reply;
    const events = vi.fn();
    window.addEventListener(NOTIFICATION_COUNTS_EVENT, events);
    connectNotificationCounts("7");
    const client = onlyClient();
    client.connect();
    client.push(PUSHED);
    const location = window.location.href;
    enableSessionKeepAlive();

    await vi.advanceTimersByTimeAsync(KEEP_ALIVE_INTERVAL_MS);

    expect(pollRequests).toBe(1);
    expect(counts()).toEqual(PUSHED);
    expect(events).toHaveBeenCalledOnce();
    expect(window.location.href).toBe(location);
    window.removeEventListener(NOTIFICATION_COUNTS_EVENT, events);
  });

  it("sends one keep-alive when an outage in a hidden tab crosses the five-minute deadline", async () => {
    connectNotificationCounts("7");
    const client = onlyClient();
    connectWithCounts(client);
    enableSessionKeepAlive();
    await vi.advanceTimersByTimeAsync(60 * 1000);
    hideTab();
    client.drop();

    await vi.advanceTimersByTimeAsync(KEEP_ALIVE_INTERVAL_MS - 60 * 1000);

    expect(pollRequests).toBe(1);
  });

  it("is skipped when a foreground fallback request went out in the last five minutes", async () => {
    connectNotificationCounts("7");
    const client = onlyClient();
    connectWithCounts(client);
    enableSessionKeepAlive();
    await vi.advanceTimersByTimeAsync(30 * 1000);
    client.drop();

    // Fallback polls at 1:30, 2:30, 3:30 and 4:30; the keep-alive due at 5:00 is not sent.
    await vi.advanceTimersByTimeAsync(KEEP_ALIVE_INTERVAL_MS - 30 * 1000 + 10 * 1000);

    expect(pollRequests).toBe(4);
  });
});
