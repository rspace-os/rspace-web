import { QueryClient } from "@tanstack/react-query";

/*
 * The app bar and the help button each read the navigation data, and dialogs
 * render their own app bar, often in a separate React island. This
 * module-level client lets every one of them share a single request per page
 * load without a QueryClientProvider.
 *
 * This module imports nothing else so that the test setup files can reset the
 * client without loading the hook (and with it the real axios module) before
 * a test file's `vi.mock` calls take effect.
 */
export const uiNavigationDataQueryClient = new QueryClient({
  // No QueryClientProvider mounts this client, so it never hears online events
  // and would never resume a request paused while the browser reports offline.
  defaultOptions: { queries: { networkMode: "always" } },
});

export const uiNavigationDataQueryKey = ["rspace.uiNavigationData"] as const;
