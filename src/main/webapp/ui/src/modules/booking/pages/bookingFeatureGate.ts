import type { QueryClient } from "@tanstack/react-query";
import { redirect } from "@tanstack/react-router";
import { featureFlagsQueryOptions } from "@/featureFlags/queries";

/**
 * Sends the browser to the workspace unless Booking is enabled. A failed flags read counts as disabled. The whole
 * document reloads because the workspace is not a route of this app.
 */
export async function requireBookingEnabled(queryClient: QueryClient): Promise<void> {
  const flags = await queryClient.ensureQueryData(featureFlagsQueryOptions()).catch(() => null);
  if (!flags?.flags.bookingEnabled.value) throw redirect({ href: "/workspace", reloadDocument: true });
}
