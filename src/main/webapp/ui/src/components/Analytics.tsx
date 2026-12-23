import { runInAction } from "mobx";
import posthog from "posthog-js";
import { PostHogProvider, usePostHog } from "posthog-js/react";
import React, { useContext, useEffect } from "react";
import axios from "@/common/axios";
import AnalyticsContext from "../stores/contexts/Analytics";

type SegmentAnalytics = {
  initialize: unknown;
  invoked: boolean;
  methods: Array<string>;
  factory: (method: unknown) => (...args: unknown[]) => typeof window.analytics;
  push: (...args: unknown[]) => void;
  load: (key: string, options?: unknown) => void;
  identify: (userId: string) => void;
  track: (event: string, properties?: Record<string, unknown>) => void;
  page: (properties?: Record<string, unknown>) => void;
  addSourceMiddleware: (middleware: SegmentSourceMiddleware) => void;
  _loadOptions: unknown;
  _writeKey: string;
  SNIPPET_VERSION: string;
};

type SegmentSourceMiddleware = (context: {
  payload: { obj: { properties?: Record<string, unknown>; context?: { page?: Record<string, unknown> } } };
  next: (payload: unknown) => void;
}) => void;

type AnalyticsBridge = {
  track: SegmentAnalytics["track"];
  _queue?: Array<[string, Record<string, unknown> | undefined]>;
};

declare global {
  interface Window {
    analytics: SegmentAnalytics | AnalyticsBridge;
  }
}

const ONE_MINUTE_IN_MS = 60 * 60 * 1000;

/*
 * Every root waits on the one shared request, so a transient failure would
 * leave all of them without analytics until the next mount. Network errors and
 * 5xx replies are retried after these delays; other errors are not.
 */
const SETTINGS_RETRY_DELAYS_MS = [250, 1000];

function isTransient(error: unknown): boolean {
  if (!axios.isAxiosError(error)) return false;
  const status = error.response?.status;
  return status === undefined || status >= 500;
}

async function withRetries<T>(request: () => Promise<T>): Promise<T> {
  for (const delayMs of SETTINGS_RETRY_DELAYS_MS) {
    try {
      return await request();
    } catch (e) {
      if (!isTransient(e)) throw e;
      await new Promise((resolve) => setTimeout(resolve, delayMs));
    }
  }
  return request();
}

/*
 * A publication link's last path segment is a secret: for a link-only
 * publication, anyone with the URL can read it. Analytics providers record
 * page URLs by default, so replace that segment before anything is sent.
 */
const PUBLICATION_LINK = /(\/public\/publishedView\/(?:document|notebook)\/)[^/?#\s]+/g;

function isPublicationPage(): boolean {
  return /^\/public\/publishedView\/(?:document|notebook)\//.test(window.location.pathname);
}

export function redactPublicationLinks(text: string): string {
  return text.replace(PUBLICATION_LINK, "$1[redacted]");
}

/*
 * Rewrites strings in place at any depth: providers nest page URLs inside
 * objects and arrays, such as PostHog's `$web_vitals` metrics.
 */
function redactStringValues(container: Record<string, unknown> | unknown[] | undefined): void {
  if (!container) return;
  for (const [key, value] of Object.entries(container)) {
    if (typeof value === "string") {
      (container as Record<string, unknown>)[key] = redactPublicationLinks(value);
    } else if (value !== null && typeof value === "object") {
      redactStringValues(value as Record<string, unknown> | unknown[]);
    }
  }
}

function loadIntercom({
  analyticsServerKey,
  analyticsUserId,
  loggedIn,
}: {
  analyticsServerKey: string;
  analyticsUserId?: string;
  loggedIn: boolean;
}): Promise<void> {
  return new Promise((resolve, reject) => {
    try {
      // Segment loads Intercom, hide the intercom icon as we use Lighthouse (HelpDocs.js)
      // @ts-expect-error we're not passing the app_id here
      window.intercomSettings = {
        hide_default_launcher: true,
        // place intercom in same position as lighthouse
        horizontal_padding: 120,
      };

      const existingAnalytics = window.analytics;
      const queuedEvents =
        existingAnalytics &&
        "_queue" in existingAnalytics &&
        !("initialize" in existingAnalytics) &&
        !("invoked" in existingAnalytics)
          ? existingAnalytics._queue
          : undefined;
      if (queuedEvents) {
        // The Segment snippet needs an array, not the legacy RS.trackEvent bridge.
        Reflect.deleteProperty(window, "analytics");
      }

      // Segment tracking
      // The following code is copied from https://segment.com/docs/connections/sources/catalog/libraries/website/javascript/quickstart/
      (() => {
        // Create a queue, but don't obliterate an existing one!
        // biome-ignore lint/suspicious/noAssignInExpressions: initial biome migration
        var analytics = (window.analytics = window.analytics || []) as SegmentAnalytics;
        // If the real analytics.js is already on the page return.
        if (analytics.initialize) return;
        // If the snippet was invoked already show an error.
        if (analytics.invoked) {
          if (window.console && console.error) {
            console.error("Segment snippet included twice.");
          }
          return;
        }
        // Invoked flag, to make sure the snippet
        // is never invoked twice.
        analytics.invoked = true;
        // A list of the methods in Analytics.js to stub.
        analytics.methods = [
          "trackSubmit",
          "trackClick",
          "trackLink",
          "trackForm",
          "pageview",
          "identify",
          "reset",
          "group",
          "track",
          "ready",
          "alias",
          "debug",
          "page",
          "once",
          "off",
          "on",
          "addSourceMiddleware",
          "addIntegrationMiddleware",
          "setAnonymousId",
          "addDestinationMiddleware",
        ];
        // Define a factory to create stubs. These are placeholders
        // for methods in Analytics.js so that you never have to wait
        // for it to load to actually record data. The `method` is
        // stored as the first argument, so we can replay the data.
        analytics.factory =
          (method) =>
          (...args) => {
            analytics.push([method, ...args]);
            return analytics;
          };
        // For each of our methods, generate a queueing stub.
        for (let i = 0; i < analytics.methods.length; i++) {
          const key = analytics.methods[i];
          // @ts-expect-error the type of analytics[key] and analytics.factory(key) may not unify
          analytics[key] = analytics.factory(key);
        }
        // Define a method to load Analytics.js from our CDN,
        // and that will be sure to only ever load it once.
        analytics.load = (key, options) => {
          // Create an async script element based on your key.
          const script = document.createElement("script");
          script.type = "text/javascript";
          script.async = true;
          script.src = `https://cdn.segment.com/analytics.js/v1/${key}/analytics.min.js`;
          // Insert our script next to the first script element.
          const first = document.getElementsByTagName("script")[0];
          first.parentNode?.insertBefore(script, first);
          analytics._loadOptions = options;
        };
        analytics._writeKey = analyticsServerKey;
        // Add a version to keep track of what's in the wild.
        analytics.SNIPPET_VERSION = "4.15.2";
        // Load Analytics.js with your key, which will automatically
        // load the tools you've enabled for your account. Boosh!
        analytics.load(analyticsServerKey);

        analytics.addSourceMiddleware(({ payload, next }) => {
          redactStringValues(payload.obj.properties);
          redactStringValues(payload.obj.context?.page);
          next(payload);
        });
        if (analyticsUserId) analytics.identify(analyticsUserId);
        analytics.page({ loggedIn });
      })();

      queuedEvents?.forEach(([event, properties]) => {
        window.analytics.track(event, properties);
      });
      resolve();
    } catch (e) {
      console.warn("Could not load Segment", e);
      reject();
    }
  });
}

function PostHogAnalyticsContext() {
  const posthog = usePostHog();
  const analyticsContext = useContext(AnalyticsContext);

  useEffect(() => {
    runInAction(() => {
      analyticsContext.trackEvent = (name, properties) => {
        posthog.capture(name, properties);
      };
    });
  }, []);

  // biome-ignore lint/complexity/noUselessFragments: initial biome migration
  return <></>;
}

type AnalyticsArgs = {
  children: React.ReactNode;
};

type AnalyticsSetup = "posthog" | "segment" | "disabled";
let analyticsSetup: Promise<AnalyticsSetup> | undefined;

function setUpAnalyticsOnce(): Promise<AnalyticsSetup> {
  if (!analyticsSetup) {
    analyticsSetup = (async () => {
      const api = axios.create({
        baseURL: "/public",
        timeout: ONE_MINUTE_IN_MS,
      });
      const {
        data: {
          analyticsEnabled,
          analyticsServerType,
          analyticsServerHost,
          analyticsServerKey,
          analyticsUserId,
          loggedIn,
        },
      } = await withRetries(() =>
        api.get<{
          analyticsEnabled: boolean;
          analyticsServerType: "posthog" | "segment";
          analyticsServerHost: string;
          analyticsServerKey: string;
          analyticsUserId?: string;
          loggedIn: boolean;
        }>("/analyticsProperties"),
      );
      if (!analyticsEnabled) {
        // Drop events queued by RS.trackEvent and ignore later ones: the cached result never drains them.
        window.analytics = { track: () => {} };
        return "disabled";
      }
      if (analyticsServerType === "posthog") {
        const publicationPage = isPublicationPage();
        posthog.init(analyticsServerKey, {
          api_host: analyticsServerHost,
          // Replay would record a link-only publication's content, and heatmap data is keyed by the
          // unredacted page URL; the redacted pageview is enough. Elsewhere the project setting applies.
          disable_session_recording: publicationPage,
          ...(publicationPage ? { capture_heatmaps: false } : {}),
          before_send: (event) => {
            // Replay snapshots are whole DOM trees; their page URLs go through maskCapturedNetworkRequestFn.
            if (event && event.event !== "$snapshot") {
              redactStringValues(event.properties);
              redactStringValues(event.$set);
              redactStringValues(event.$set_once);
            }
            return event;
          },
          session_recording: {
            maskCapturedNetworkRequestFn: (request) => ({ ...request, name: redactPublicationLinks(request.name) }),
          },
        });
        // Sent with every event, including pageviews, so signed-in and anonymous visits can be told apart.
        posthog.register({ loggedIn });
        const analytics = window.analytics;
        const queuedEvents = analytics && "_queue" in analytics ? analytics._queue : undefined;
        window.analytics = {
          track: (event, properties) => posthog.capture(event, properties),
        };
        queuedEvents?.forEach(([event, properties]) => {
          window.analytics.track(event, properties);
        });
        return "posthog";
      }
      await loadIntercom({ analyticsServerKey, analyticsUserId, loggedIn });
      return "segment";
    })().catch((error: unknown) => {
      analyticsSetup = undefined;
      throw error;
    });
  }
  return analyticsSetup;
}

/*
 * This component sets up an analytics context. Any code that wishes to report
 * analytics events should wrap the react components in this component and
 * then use the `trackEvent` function exposed by the analytics context.
 */
export default function Analytics({ children }: AnalyticsArgs): React.ReactNode {
  const [postHogEnabled, setPostHogEnable] = React.useState(false);
  const analyticsContext = useContext(AnalyticsContext);

  useEffect(() => {
    let mounted = true;
    void setUpAnalyticsOnce()
      .then((provider) => {
        if (!mounted) return;
        setPostHogEnable(provider === "posthog");
        runInAction(() => {
          analyticsContext.isAvailable = provider !== "disabled";
          if (provider === "segment") {
            analyticsContext.trackEvent = (name, properties) => window.analytics.track(name, properties);
          }
        });
      })
      .catch(() => {
        if (!mounted) return;
        runInAction(() => {
          analyticsContext.isAvailable = false;
        });
      });
    return () => {
      mounted = false;
    };
  }, []);

  return (
    <AnalyticsContext.Provider value={analyticsContext}>
      {postHogEnabled && (
        <PostHogProvider client={posthog}>
          <PostHogAnalyticsContext />
        </PostHogProvider>
      )}
      {children}
    </AnalyticsContext.Provider>
  );
}
