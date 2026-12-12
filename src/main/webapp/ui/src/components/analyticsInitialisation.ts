/*
 * Shared across every <Analytics> root so the settings are fetched once per
 * page. It has no runtime imports so test setup can reset it without loading
 * axios before a test file's `vi.mock` calls take effect.
 */
import type { AnalyticsContextType } from "../stores/contexts/Analytics";

export type AnalyticsMode = "posthog" | "segment" | "unavailable";

export type AnalyticsInitialisationResult = {
  mode: AnalyticsMode;
  trackEvent: AnalyticsContextType["trackEvent"] | null;
};

export const analyticsInitialisation: { current: Promise<AnalyticsInitialisationResult> | null } = {
  current: null,
};

export function resetAnalyticsInitialisation(): void {
  analyticsInitialisation.current = null;
}
