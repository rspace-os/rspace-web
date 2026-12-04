/*
 * Every React root on a page renders its own <Analytics>, so the analytics
 * settings are fetched and the analytics service is initialised once per page
 * load through this shared promise.
 *
 * This module imports nothing so that the test setup files can reset it
 * without loading the component (and with it the real axios module) before a
 * test file's `vi.mock` calls take effect.
 */
export type AnalyticsMode = "posthog" | "segment" | "unavailable";

export const analyticsInitialisation: { current: Promise<AnalyticsMode> | null } = {
  current: null,
};

export function resetAnalyticsInitialisation(): void {
  analyticsInitialisation.current = null;
}
