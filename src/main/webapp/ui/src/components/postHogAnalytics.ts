import posthog from "posthog-js";

/*
 * The only module that imports posthog-js. Analytics imports it dynamically,
 * and only when the analytics settings select PostHog, so other pages never
 * download the SDK.
 */

export function initialisePostHog(key: string, host: string): void {
  posthog.init(key, { api_host: host });
}

export function capturePostHogEvent(name: string, properties?: Record<string, unknown>): void {
  posthog.capture(name, properties);
}
