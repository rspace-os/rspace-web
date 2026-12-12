import { render, screen, within } from "@testing-library/react";
import { makeAutoObservable } from "mobx";
import { observer } from "mobx-react-lite";
import { delay, HttpResponse, http } from "msw";
import { useContext } from "react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import AnalyticsContext from "@/stores/contexts/Analytics";
import Analytics from "../Analytics";

// The factory runs only if something imports posthog-js. No test here may.
const postHog = vi.hoisted(() => ({ loaded: false }));

vi.mock("posthog-js", () => {
  postHog.loaded = true;
  return { default: { init: vi.fn(), capture: vi.fn() } };
});

const ANALYTICS_PROPERTIES_URL = "/session/ajax/analyticsProperties";

const Availability = observer(function Availability({ root }: { root: string }) {
  const { isAvailable } = useContext(AnalyticsContext);
  return (
    <div role="status" aria-label={root}>
      {String(isAvailable)}
    </div>
  );
});

function renderRoot(root: string) {
  return render(
    <AnalyticsContext.Provider value={makeAutoObservable({ isAvailable: null, trackEvent: () => {} })}>
      <Analytics>
        <Availability root={root} />
      </Analytics>
    </AnalyticsContext.Provider>,
  );
}

function availabilityOf(root: string) {
  return within(screen.getByRole("status", { name: root }));
}

function countAnalyticsRequests(...replies: Array<() => Response | Promise<Response>>): { count: number } {
  const counter = { count: 0 };
  server.use(
    http.get(ANALYTICS_PROPERTIES_URL, () => {
      const reply = replies[Math.min(counter.count, replies.length - 1)];
      counter.count++;
      return reply();
    }),
  );
  return counter;
}

describe("Analytics", () => {
  test("fetches analytics settings once for several roots", async () => {
    const requests = countAnalyticsRequests(async () => {
      await delay(50);
      return HttpResponse.json({ analyticsEnabled: false });
    });

    renderRoot("first");
    renderRoot("second");

    expect(await availabilityOf("first").findByText("false")).toBeInTheDocument();
    expect(await availabilityOf("second").findByText("false")).toBeInTheDocument();
    expect(requests.count).toBe(1);
    expect(postHog.loaded).toBe(false);
  });

  test("waiting roots recover together after a transient failure", async () => {
    const requests = countAnalyticsRequests(
      () => new HttpResponse(null, { status: 500 }),
      () => HttpResponse.json({ analyticsEnabled: false }),
    );

    renderRoot("first");
    renderRoot("second");

    expect(await availabilityOf("first").findByText("false", {}, { timeout: 3000 })).toBeInTheDocument();
    expect(await availabilityOf("second").findByText("false")).toBeInTheDocument();
    expect(requests.count).toBe(2);
  });

  test("does not retry a client error", async () => {
    const restoreConsole = silenceConsole(["warn"], ["Could not load analytics settings"]);
    try {
      const requests = countAnalyticsRequests(() => new HttpResponse(null, { status: 404 }));

      renderRoot("failed");
      await vi.waitFor(() => expect(console.warn).toHaveBeenCalled());
      expect(requests.count).toBe(1);
    } finally {
      restoreConsole();
    }
  });

  test("the next root retries once the retries are used up", async () => {
    const restoreConsole = silenceConsole(["warn"], ["Could not load analytics settings"]);
    try {
      const failure = () => new HttpResponse(null, { status: 500 });
      const requests = countAnalyticsRequests(failure, failure, failure, () =>
        HttpResponse.json({ analyticsEnabled: false }),
      );

      const { unmount } = renderRoot("failed");
      await vi.waitFor(() => expect(console.warn).toHaveBeenCalled(), { timeout: 3000 });
      expect(screen.getByRole("status", { name: "failed" })).toHaveTextContent("null");
      expect(requests.count).toBe(3);
      unmount();

      renderRoot("retried");
      expect(await availabilityOf("retried").findByText("false")).toBeInTheDocument();
      expect(requests.count).toBe(4);
    } finally {
      restoreConsole();
    }
  });

  describe("with Segment", () => {
    let scriptsBefore: Set<Element>;

    beforeEach(() => {
      scriptsBefore = new Set(document.head.querySelectorAll("script"));
    });

    afterEach(() => {
      // The Segment snippet sets window.analytics.invoked, which would make the
      // next test's snippet report that it was included twice.
      // @ts-expect-error window.analytics is not optional in its declaration
      delete window.analytics;
      for (const script of document.head.querySelectorAll("script")) {
        if (!scriptsBefore.has(script)) script.remove();
      }
    });

    test("initialises Segment once", async () => {
      document.head.appendChild(document.createElement("script"));
      const errorSpy = vi.spyOn(console, "error");
      try {
        countAnalyticsRequests(() =>
          HttpResponse.json({
            analyticsEnabled: true,
            analyticsServerType: "segment",
            analyticsServerHost: "",
            analyticsServerKey: "test-key",
            analyticsUserId: "test-user",
          }),
        );

        renderRoot("first");
        renderRoot("second");

        expect(await availabilityOf("first").findByText("true")).toBeInTheDocument();
        expect(await availabilityOf("second").findByText("true")).toBeInTheDocument();
        expect(errorSpy).not.toHaveBeenCalledWith("Segment snippet included twice.");
        expect(postHog.loaded).toBe(false);
      } finally {
        errorSpy.mockRestore();
      }
    });
  });
});
