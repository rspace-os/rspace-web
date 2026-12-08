import { render, screen } from "@testing-library/react";
import { makeAutoObservable, reaction } from "mobx";
import { observer } from "mobx-react-lite";
import { HttpResponse, http } from "msw";
import { useContext, useEffect } from "react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import AnalyticsContext from "@/stores/contexts/Analytics";

/*
 * Analytics is imported inside each test, after this mock is in place, so the
 * factory runs only if something imports posthog-js. The factory result is
 * cached for the rest of the file, so the tests that must not load PostHog run
 * first.
 */
const postHog = vi.hoisted(() => ({
  loaded: false,
  init: vi.fn(),
  capture: vi.fn(),
}));

vi.mock("posthog-js", () => {
  postHog.loaded = true;
  return { default: { init: postHog.init, capture: postHog.capture } };
});

const ANALYTICS_PROPERTIES_URL = "/session/ajax/analyticsProperties";

function replyWithSettings(settings: Record<string, unknown>) {
  server.use(http.get(ANALYTICS_PROPERTIES_URL, () => HttpResponse.json(settings)));
}

const POSTHOG_SETTINGS = {
  analyticsEnabled: true,
  analyticsServerType: "posthog",
  analyticsServerHost: "https://posthog.invalid",
  analyticsServerKey: "test-key",
  analyticsUserId: "test-user",
};

const Availability = observer(function Availability({ root }: { root: string }) {
  const { isAvailable } = useContext(AnalyticsContext);
  return <div data-testid={root}>{String(isAvailable)}</div>;
});

/*
 * Sends an event the moment this root's context reports that analytics are
 * available, as a consumer reacting to readiness would.
 */
function TrackWhenReady() {
  const analyticsContext = useContext(AnalyticsContext);
  useEffect(
    () =>
      reaction(
        () => analyticsContext.isAvailable,
        (isAvailable) => {
          if (isAvailable) analyticsContext.trackEvent("ready");
        },
      ),
    [analyticsContext],
  );
  return null;
}

async function renderRoot(root: string) {
  const { default: Analytics } = await import("../Analytics");
  return render(
    <AnalyticsContext.Provider value={makeAutoObservable({ isAvailable: null, trackEvent: () => {} })}>
      <Analytics>
        <TrackWhenReady />
        <Availability root={root} />
      </Analytics>
    </AnalyticsContext.Provider>,
  );
}

describe("Analytics loads PostHog only when the settings select it", () => {
  test("does not load PostHog when analytics are disabled", async () => {
    replyWithSettings({ analyticsEnabled: false });

    await renderRoot("disabled");

    expect(await screen.findByText("false", { selector: "[data-testid='disabled']" })).toBeInTheDocument();
    expect(postHog.loaded).toBe(false);
  });

  describe("with Segment", () => {
    let scriptsBefore: Set<Element>;

    beforeEach(() => {
      scriptsBefore = new Set(document.head.querySelectorAll("script"));
      // The Segment snippet inserts its script before the first script element.
      document.head.appendChild(document.createElement("script"));
    });

    afterEach(() => {
      // @ts-expect-error window.analytics is not optional in its declaration
      delete window.analytics;
      for (const script of document.head.querySelectorAll("script")) {
        if (!scriptsBefore.has(script)) script.remove();
      }
    });

    test("does not load PostHog for Segment", async () => {
      replyWithSettings({ ...POSTHOG_SETTINGS, analyticsServerType: "segment" });

      await renderRoot("segment");

      expect(await screen.findByText("true", { selector: "[data-testid='segment']" })).toBeInTheDocument();
      expect(postHog.loaded).toBe(false);
    });
  });

  test("each root can track as soon as it observes readiness", async () => {
    replyWithSettings(POSTHOG_SETTINGS);

    await renderRoot("first");
    await renderRoot("second");

    expect(await screen.findByText("true", { selector: "[data-testid='first']" })).toBeInTheDocument();
    expect(await screen.findByText("true", { selector: "[data-testid='second']" })).toBeInTheDocument();
    expect(postHog.init).toHaveBeenCalledTimes(1);
    expect(postHog.init).toHaveBeenCalledWith("test-key", { api_host: "https://posthog.invalid" });
    expect(postHog.capture.mock.calls).toEqual([
      ["ready", undefined],
      ["ready", undefined],
    ]);
  });

  // Runs last: Vitest keeps a module mock's failure for the rest of the file.
  test("a failed PostHog chunk leaves analytics unavailable and children usable", async () => {
    const restoreConsole = silenceConsole(["warn"], ["Could not load PostHog"]);
    postHog.init.mockClear();
    vi.doMock("../postHogAnalytics", () => {
      throw new Error("Failed to fetch dynamically imported module");
    });
    try {
      replyWithSettings(POSTHOG_SETTINGS);

      await renderRoot("failed");

      expect(await screen.findByText("false", { selector: "[data-testid='failed']" })).toBeInTheDocument();
      expect(console.warn).toHaveBeenCalledTimes(1);
      expect(postHog.init).not.toHaveBeenCalled();
    } finally {
      vi.doUnmock("../postHogAnalytics");
      restoreConsole();
    }
  });
});
