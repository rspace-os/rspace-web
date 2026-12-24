import { vi } from "vitest";

/** Stands in for SockJS; counts constructions. */
export class FakeSockJS {
  static instances = 0;

  constructor() {
    FakeSockJS.instances++;
  }
}

type Subscription = { destination: string; callback: (message: { body: string }) => void };

/** Stands in for `@stomp/stompjs`'s Client; tests drive its connection events. */
export class FakeStompClient {
  static instances: Array<FakeStompClient> = [];

  onConnect: () => void = () => {};
  onStompError: (frame: unknown) => void = () => {};
  onWebSocketClose: () => void = () => {};
  /** Every subscription made, including those of earlier connections. */
  subscriptions: Array<Subscription> = [];
  /** The current connection's subscriptions; a closed connection receives nothing. */
  liveSubscriptions: Array<Subscription> = [];
  activate = vi.fn();
  deactivate = vi.fn(() => {
    this.liveSubscriptions = [];
    return Promise.resolve();
  });

  constructor(readonly config: { webSocketFactory: () => unknown }) {
    FakeStompClient.instances.push(this);
  }

  subscribe(destination: string, callback: Subscription["callback"]) {
    this.subscriptions.push({ destination, callback });
    this.liveSubscriptions.push({ destination, callback });
    return { unsubscribe: () => {} };
  }

  connect() {
    this.onConnect();
  }

  drop() {
    this.liveSubscriptions = [];
    this.onWebSocketClose();
  }

  push(body: unknown) {
    for (const subscription of this.liveSubscriptions) subscription.callback({ body: JSON.stringify(body) });
  }
}
