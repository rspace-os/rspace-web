import { vi } from "vitest";

vi.mock("@/hooks/websockets/useWebSocketNotifications", () => {
  const counts = () => ({
    notificationCount: 0,
    messageCount: 0,
    specialMessageCount: 0,
    connectionStatus: "connected" as const,
  });
  return {
    __esModule: true,
    default: vi.fn(counts),
    useNotificationCounts: vi.fn(counts),
  };
});
