import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { makeAutoObservable, reaction } from "mobx";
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
  expect(posthog.init).toHaveBeenCalledExactlyOnceWith(
    "test-key",
    expect.objectContaining({ api_host: "https://analytics.example.com" }),
  );
  expect(posthog.register).toHaveBeenCalledExactlyOnceWith({ loggedIn: false });
  await user.click(buttons[0]);
  expect(posthog.capture).toHaveBeenCalledWith("React event", { source: "test" });
});

it("tracks an event sent as soon as PostHog becomes available", async () => {
  server.use(
    http.get("/public/analyticsProperties", () =>
      HttpResponse.json({ analyticsEnabled: true, analyticsServerType: "posthog", analyticsServerKey: "test-key" }),
    ),
  );
  const { Analytics, Status, AnalyticsContext, context } = await loadAnalytics();
  const stopReaction = reaction(
    () => context.isAvailable,
    (isAvailable) => {
      if (isAvailable) context.trackEvent("Ready");
    },
  );
  try {
    render(
      <AnalyticsContext.Provider value={context}>
        <Analytics>
          <Status />
        </Analytics>
      </AnalyticsContext.Provider>,
    );
    await screen.findByRole("button", { name: "true" });
    expect(posthog.capture).toHaveBeenCalledExactlyOnceWith("Ready", undefined);
  } finally {
    stopReaction();
  }
});

it("redacts publication link tokens from PostHog events and replay URLs", async () => {
  server.use(
    http.get("/public/analyticsProperties", () =>
      HttpResponse.json({
        analyticsEnabled: true,
        analyticsServerType: "posthog",
        analyticsServerKey: "test-key",
        loggedIn: false,
      }),
    ),
  );
  const { Analytics, Status } = await loadAnalytics();
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  await screen.findByRole("button", { name: "true" });
  const init = posthog.init;
  const [, config] = vi.mocked(init).mock.calls[0];
  const beforeSend = config?.before_send as (event: unknown) => unknown;
  const secretUrl = "https://rspace.example/public/publishedView/notebook/s3cret?initialRecordToDisplay=3";
  expect(
    beforeSend({
      event: "$pageview",
      properties: { $current_url: secretUrl, $pathname: "/public/publishedView/document/s3cret", loggedIn: false },
      $set_once: { $initial_current_url: secretUrl },
    }),
  ).toEqual({
    event: "$pageview",
    properties: {
      $current_url: "https://rspace.example/public/publishedView/notebook/[redacted]?initialRecordToDisplay=3",
      $pathname: "/public/publishedView/document/[redacted]",
      loggedIn: false,
    },
    $set_once: {
      $initial_current_url: "https://rspace.example/public/publishedView/notebook/[redacted]?initialRecordToDisplay=3",
    },
  });
  expect(
    beforeSend({
      event: "$web_vitals",
      properties: {
        $web_vitals_LCP_event: { name: "LCP", value: 1200, $current_url: secretUrl, entries: [secretUrl] },
      },
    }),
  ).toEqual({
    event: "$web_vitals",
    properties: {
      $web_vitals_LCP_event: {
        name: "LCP",
        value: 1200,
        $current_url: "https://rspace.example/public/publishedView/notebook/[redacted]?initialRecordToDisplay=3",
        entries: ["https://rspace.example/public/publishedView/notebook/[redacted]?initialRecordToDisplay=3"],
      },
    },
  });
  expect(config?.disable_session_recording).toBe(false);
  expect(config).not.toHaveProperty("capture_heatmaps");
  const maskRequest = config?.session_recording?.maskCapturedNetworkRequestFn;
  expect(maskRequest?.({ name: secretUrl } as never)).toEqual({
    name: "https://rspace.example/public/publishedView/notebook/[redacted]?initialRecordToDisplay=3",
  });
});

it("turns off session replay and heatmaps on publication pages", async () => {
  server.use(
    http.get("/public/analyticsProperties", () =>
      HttpResponse.json({
        analyticsEnabled: true,
        analyticsServerType: "posthog",
        analyticsServerKey: "test-key",
        loggedIn: false,
      }),
    ),
  );
  window.history.pushState({}, "", "/public/publishedView/document/s3cret");
  try {
    const { Analytics, Status } = await loadAnalytics();
    render(
      <Analytics>
        <Status />
      </Analytics>,
    );
    await screen.findByRole("button", { name: "true" });
    const init = posthog.init;
    expect(vi.mocked(init).mock.calls[0][1]).toMatchObject({
      disable_session_recording: true,
      capture_heatmaps: false,
    });
  } finally {
    window.history.pushState({}, "", "/");
  }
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

it("retries network errors and 5xx replies within one setup", async () => {
  let requests = 0;
  server.use(
    http.get("/public/analyticsProperties", () => {
      requests++;
      if (requests === 1) return HttpResponse.error();
      if (requests === 2) return new HttpResponse(null, { status: 503 });
      return HttpResponse.json({
        analyticsEnabled: true,
        analyticsServerType: "posthog",
        analyticsServerKey: "test-key",
      });
    }),
  );
  const { Analytics, Status } = await loadAnalytics();
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  expect(await screen.findByRole("button", { name: "true" }, { timeout: 3000 })).toBeInTheDocument();
  expect(requests).toBe(3);
  expect(posthog.init).toHaveBeenCalledTimes(1);
});

it("does not retry a client error", async () => {
  let requests = 0;
  server.use(
    http.get("/public/analyticsProperties", () => {
      requests++;
      return new HttpResponse(null, { status: 404 });
    }),
  );
  const { Analytics, Status } = await loadAnalytics();
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  expect(await screen.findByRole("button", { name: "false" })).toBeInTheDocument();
  expect(requests).toBe(1);
});

it("handles a failed properties request and lets a later mount retry", async () => {
  let requests = 0;
  server.use(
    http.get("/public/analyticsProperties", () => {
      requests++;
      return requests <= 3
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
  await screen.findByRole("button", { name: "false" }, { timeout: 3000 });
  expect(requests).toBe(3);
  render(
    <Analytics>
      <Status />
    </Analytics>,
  );
  await screen.findByRole("button", { name: "true" });
  expect(requests).toBe(4);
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
    const middlewareCall = (window.analytics as unknown as unknown[][]).find(
      ([method]) => method === "addSourceMiddleware",
    );
    const middleware = middlewareCall?.[1] as (context: { payload: unknown; next: (payload: unknown) => void }) => void;
    const next = vi.fn();
    middleware({
      payload: {
        obj: {
          properties: { url: "https://rspace.example/public/publishedView/document/s3cret", loggedIn: true },
          context: { page: { path: "/public/publishedView/document/s3cret", title: "Doc" } },
        },
      },
      next,
    });
    expect(next).toHaveBeenCalledExactlyOnceWith({
      obj: {
        properties: { url: "https://rspace.example/public/publishedView/document/[redacted]", loggedIn: true },
        context: { page: { path: "/public/publishedView/document/[redacted]", title: "Doc" } },
      },
    });
    expect(
      document.querySelectorAll('script[src="https://cdn.segment.com/analytics.js/v1/segment-key/analytics.min.js"]'),
    ).toHaveLength(1);
    expect(posthog.init).not.toHaveBeenCalled();
  } finally {
    entrypoint.remove();
  }
});
