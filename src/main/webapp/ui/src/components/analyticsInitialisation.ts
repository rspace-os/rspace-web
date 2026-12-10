/*
 * Shared across every <Analytics> root so the settings are fetched once per
 * page. It imports nothing so test setup can reset it without loading axios
 * before a test file's `vi.mock` calls take effect.
 */
export type AnalyticsMode = "posthog" | "segment" | "unavailable";

export const analyticsInitialisation: { current: Promise<AnalyticsMode> | null } = {
  current: null,
};

export function resetAnalyticsInitialisation(): void {
  analyticsInitialisation.current = null;
}
