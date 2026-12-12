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
  subscriptions: Array<Subscription> = [];
  activate = vi.fn();
  deactivate = vi.fn(() => Promise.resolve());

  constructor(readonly config: { webSocketFactory: () => unknown }) {
    FakeStompClient.instances.push(this);
  }

  subscribe(destination: string, callback: Subscription["callback"]) {
    this.subscriptions.push({ destination, callback });
    return { unsubscribe: () => {} };
  }

  connect() {
    this.onConnect();
  }

  drop() {
    this.onWebSocketClose();
  }

  push(body: unknown) {
    for (const subscription of this.subscriptions) subscription.callback({ body: JSON.stringify(body) });
  }
}
