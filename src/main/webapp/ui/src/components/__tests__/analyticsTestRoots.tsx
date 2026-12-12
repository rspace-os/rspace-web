import { render, screen, within } from "@testing-library/react";
import { makeAutoObservable, reaction } from "mobx";
import { observer } from "mobx-react-lite";
import { HttpResponse, http } from "msw";
import { useContext, useEffect } from "react";
import { server } from "@/__tests__/mswServer";
import AnalyticsContext from "@/stores/contexts/Analytics";

export const POSTHOG_SETTINGS = {
  analyticsEnabled: true,
  analyticsServerType: "posthog",
  analyticsServerHost: "https://posthog.invalid",
  analyticsServerKey: "test-key",
  analyticsUserId: "test-user",
};

export function replyWithSettings(settings: Record<string, unknown>): void {
  server.use(http.get("/session/ajax/analyticsProperties", () => HttpResponse.json(settings)));
}

const Availability = observer(function Availability({ root }: { root: string }) {
  const { isAvailable } = useContext(AnalyticsContext);
  return (
    <div role="status" aria-label={root}>
      {String(isAvailable)}
    </div>
  );
});

export function availabilityOf(root: string) {
  return within(screen.getByRole("status", { name: root }));
}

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

/*
 * Analytics is imported lazily so that a test file's module mocks are in place
 * before anything can import posthog-js.
 */
export async function renderRoot(root: string): Promise<ReturnType<typeof render>> {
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
