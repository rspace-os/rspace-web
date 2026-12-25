import { act, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { FakeStompClient } from "@/hooks/websockets/__tests__/fakeStomp";
import { resetNotificationCountsForTests } from "@/hooks/websockets/notificationCounts";
import useWebSocketNotifications from "@/hooks/websockets/useWebSocketNotifications";
import ToolbarSocial from "../ToolbarSocial";

vi.mock("@stomp/stompjs", async () => ({
  Client: (await import("@/hooks/websockets/__tests__/fakeStomp")).FakeStompClient,
}));
vi.mock("sockjs-client", async () => ({
  default: (await import("@/hooks/websockets/__tests__/fakeStomp")).FakeSockJS,
}));

function AppBarCounter() {
  const { notificationCount, messageCount } = useWebSocketNotifications("7");
  return <output aria-label="app bar total">{notificationCount + messageCount}</output>;
}

afterEach(() => {
  resetNotificationCountsForTests();
  FakeStompClient.instances = [];
});

describe("ToolbarSocial", () => {
  it("shows the counts from the app bar's connection without opening another", async () => {
    render(
      <>
        <AppBarCounter />
        <ToolbarSocial />
      </>,
    );
    expect(FakeStompClient.instances).toHaveLength(1);
    const [client] = FakeStompClient.instances;

    act(() => {
      client.connect();
      client.push({ notificationCount: 2, messageCount: 5, specialMessageCount: 0 });
    });

    expect(client.subscriptions).toHaveLength(1);
    expect(screen.getByRole("status", { name: "app bar total" })).toHaveTextContent("7");
    const notifications = await screen.findByRole("button", { name: "common:toolbar.notifications" });
    expect(within(notifications).getByText("2")).toBeInTheDocument();
    expect(
      within(screen.getByRole("button", { name: "common:toolbar.receivedMessages" })).getByText("5"),
    ).toBeInTheDocument();
  });
});
