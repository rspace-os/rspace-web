import { QueryClient } from "@tanstack/react-query";

/**
 * The query client that a JSP page's app bar and its other React islands share, so a read they both make goes out
 * once per page load. Each island is its own bundle and React root; the module graph is all they share, so this module
 * hands the same client to each entry point, which passes it to its root's QueryClientProvider.
 */
export const pageQueryClient = new QueryClient();
