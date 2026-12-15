import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { makeAutoObservable } from "mobx";
import { HttpResponse, http } from "msw";
import posthog from "posthog-js";
import { StrictMode, useContext } from "react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";

// Keeps one React instance across vi.resetModules(), which each test uses to
// reset the module-level setup promise in Analytics.tsx.
vi.mock("react", async (importOriginal) => importOriginal());
vi.mock("posthog-js", () => ({ default: { init: vi.fn(), capture: vi.fn(), register: vi.fn() } }));

beforeEach(() => {
  vi.resetModules();
  vi.clearAllMocks();
  Reflect.deleteProperty(window, "analytics");
});

afterEach(() => {
  document.querySelectorAll('script[src^="https://cdn.segment.com/analytics.js/"]').forEach((script) => {
    script.remove();
  });
});

async function loadAnalytics() {
  const { default: Analytics } = await import("../Analytics");
  const { default: AnalyticsContext } = await import("@/stores/contexts/Analytics");
  const { observer } = await import("mobx-react-lite");
  const context = makeAutoObservable({
    isAvailable: null as boolean | null,
    trackEvent: vi.fn(),
  });
  const Status = observer(() => {
    const analytics = useContext(AnalyticsContext);
    return (
      <button type="button" onClick={() => analytics.trackEvent("React event", { source: "test" })}>
        {String(analytics.isAvailable)}
      </button>
    );
  });
  return { Analytics, AnalyticsContext, context, Status };
}

it("shares properties and PostHog initialization across Analytics trees", async () => {
  let requests = 0;
  server.use(
    http.get("/public/analyticsProperties", () => {
      requests++;
      return HttpResponse.json({
        analyticsEnabled: true,
        analyticsServerType: "posthog",
        analyticsServerHost: "https://analytics.example.com",
        analyticsServerKey: "test-key",
        loggedIn: false,
      });
    }),
  );
  const user = userEvent.setup();
  const { Analytics, Status, AnalyticsContext, context } = await loadAnalytics();
  const otherContext = makeAutoObservable({ ...context, isAvailable: null });
  render(
    <StrictMode>
      <AnalyticsContext.Provider value={context}>
        <Analytics>
          <Status />
        </Analytics>
      </AnalyticsContext.Provider>
    </StrictMode>,
  );
  render(
    <AnalyticsContext.Provider value={otherContext}>
      <Analytics>
        <Status />
      </Analytics>
    </AnalyticsContext.Provider>,
  );
  await waitFor(() => expect(screen.getAllByRole("button", { name: "true" })).toHaveLength(2));
  const buttons = screen.getAllByRole("button", { name: "true" });
  expect(requests).toBe(1);
  expect(posthog.init).toHaveBeenCalledExactlyOnceWith("test-key", { api_host: "https://analytics.example.com" });
  expect(posthog.register).toHaveBeenCalledExactlyOnceWith({ loggedIn: false });
  await user.click(buttons[0]);
  expect(posthog.capture).toHaveBeenCalledWith("React event", { source: "test" });
});

it("replays legacy events queued before initialization and captures subsequent events", async () => {
  server.use(
    http.get("/public/analyticsProperties", () =>
      HttpResponse.json({
        analyticsEnabled: true,
        analyticsServerType: "posthog",
        analyticsServerKey: "test-key",
      }),
    ),
  );
  const queue: Array<[string, Record<string, unknown> | undefined]> = [];
  window.analytics = {
    _queue: queue,
    track: (event, properties) => {
      queue.push([event, properties]);
    },
  };
  window.analytics.track("Before init", { queued: true });
  const { Analytics, Status } = await loadAnalytics();
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  await screen.findByRole("button", { name: "true" });
  expect(posthog.capture).toHaveBeenNthCalledWith(1, "Before init", { queued: true });
  window.analytics.track("After init", { queued: false });
  expect(posthog.capture).toHaveBeenNthCalledWith(2, "After init", { queued: false });
  expect(posthog.capture).toHaveBeenCalledTimes(2);
});

it("keeps analytics unavailable when disabled and stops queueing legacy events", async () => {
  server.use(http.get("/public/analyticsProperties", () => HttpResponse.json({ analyticsEnabled: false })));
  const queue: Array<[string, Record<string, unknown> | undefined]> = [];
  window.analytics = {
    _queue: queue,
    track: (event, properties) => {
      queue.push([event, properties]);
    },
  };
  window.analytics.track("Before init", { queued: true });
  const { Analytics, Status } = await loadAnalytics();
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  expect(await screen.findByRole("button", { name: "false" })).toBeInTheDocument();
  expect(posthog.init).not.toHaveBeenCalled();
  window.analytics.track("After init", { queued: false });
  expect(queue).toEqual([["Before init", { queued: true }]]);
  expect(window.analytics).not.toHaveProperty("_queue");
  expect(posthog.capture).not.toHaveBeenCalled();
});

it("handles a failed properties request and lets a later mount retry", async () => {
  let requests = 0;
  server.use(
    http.get("/public/analyticsProperties", () => {
      requests++;
      return requests === 1
        ? new HttpResponse(null, { status: 503 })
        : HttpResponse.json({ analyticsEnabled: true, analyticsServerType: "posthog", analyticsServerKey: "test-key" });
    }),
  );
  const queue: Array<[string, Record<string, unknown> | undefined]> = [];
  window.analytics = {
    _queue: queue,
    track: (event, properties) => {
      queue.push([event, properties]);
    },
  };
  window.analytics.track("Before failure", { queued: true });
  const { Analytics, Status, AnalyticsContext, context } = await loadAnalytics();
  render(
    <AnalyticsContext.Provider value={context}>
      <Analytics>
        <Status />
      </Analytics>
    </AnalyticsContext.Provider>,
  );
  await screen.findByRole("button", { name: "false" });
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  await screen.findByRole("button", { name: "true" });
  expect(requests).toBe(2);
  expect(posthog.init).toHaveBeenCalledTimes(1);
  expect(posthog.capture).toHaveBeenCalledExactlyOnceWith("Before failure", { queued: true });
});

it("replays legacy events through Segment and loads its script once across mounts", async () => {
  server.use(
    http.get("/public/analyticsProperties", () =>
      HttpResponse.json({
        analyticsEnabled: true,
        analyticsServerType: "segment",
        analyticsServerKey: "segment-key",
        analyticsUserId: "test-user",
        loggedIn: true,
      }),
    ),
  );
  const queue: Array<[string, Record<string, unknown> | undefined]> = [];
  window.analytics = {
    _queue: queue,
    track: (event, properties) => {
      queue.push([event, properties]);
    },
  };
  window.analytics.track("Before init", { queued: true });
  // The snippet inserts its script before the first script already on the page.
  const entrypoint = document.createElement("script");
  document.head.appendChild(entrypoint);
  const user = userEvent.setup();
  const { Analytics, Status } = await loadAnalytics();
  try {
    render(
      <StrictMode>
        <Analytics>
          <Status />
        </Analytics>
      </StrictMode>,
    );
    await user.click(await screen.findByRole("button", { name: "true" }));
    window.analytics.track("After init", { queued: false });
    render(
      <Analytics>
        <Status />
      </Analytics>,
    );
    await waitFor(() => expect(screen.getAllByRole("button", { name: "true" })).toHaveLength(2));
    expect(window.analytics).toEqual(
      expect.arrayContaining([
        ["identify", "test-user"],
        ["page", { loggedIn: true }],
        ["track", "Before init", { queued: true }],
        ["track", "React event", { source: "test" }],
        ["track", "After init", { queued: false }],
      ]),
    );
    expect(queue).toEqual([["Before init", { queued: true }]]);
    expect(
      document.querySelectorAll('script[src="https://cdn.segment.com/analytics.js/v1/segment-key/analytics.min.js"]'),
    ).toHaveLength(1);
    expect(posthog.init).not.toHaveBeenCalled();
  } finally {
    entrypoint.remove();
  }
});
