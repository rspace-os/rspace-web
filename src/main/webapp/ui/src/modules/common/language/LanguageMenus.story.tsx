import { ThemeProvider } from "@mui/material/styles";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRouteWithContext,
  createRoute,
  createRouter,
  RouterProvider,
} from "@tanstack/react-router";
import { Suspense, useState } from "react";
import testAccentColor from "@/__tests__/accentColor.json";
import createAccentedTheme from "@/accentedTheme";
import MuiAppBar from "@/components/AppBar";
import { getGetCurrentUserQueryKey } from "@/modules/common/api/v2/generated/users/users";
import { ensureApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import { seedAppBarQueries } from "@/modules/common/app/AppBar.story";
import AppShell, { type AppBarRouteContext } from "@/modules/common/app/AppShell";
import { MuiLanguageChoice } from "./MuiLanguageMenu";

ensureApiV2TokenProvider();

function storyQueryClient() {
  return new QueryClient({ defaultOptions: { queries: { retry: false } } });
}

/**
 * The app's AppShell, with the Base UI app bar and its Language entry, on two in-app pages. Pass a query client to
 * keep its cache across a remount (an in-app navigation keeps it; a full page load does not). When `signedIn` is
 * false the current user is not seeded, so it is read from the server, and the page allows anonymous visitors.
 */
export function BaseUiLanguageMenuStory({
  queryClient,
  signedIn = true,
  reload,
}: {
  queryClient?: QueryClient;
  signedIn?: boolean;
  /** Replaces the page reload after a save, which a story cannot perform. */
  reload?: () => void;
}) {
  const [{ client, router }] = useState(() => {
    const seeded = queryClient ?? storyQueryClient();
    seedAppBarQueries(seeded);
    if (!signedIn) seeded.removeQueries({ queryKey: getGetCurrentUserQueryKey() });
    const history = createMemoryHistory({ initialEntries: ["/"] });
    const rootRoute = createRootRouteWithContext<AppBarRouteContext>()({
      component: () => <AppShell reloadPage={reload} />,
      beforeLoad: (): AppBarRouteContext => ({
        appBar: { currentPage: "workspace", authenticated: signedIn },
      }),
    });
    const firstPage = createRoute({
      getParentRoute: () => rootRoute,
      path: "/",
      // The app's route types do not know this story's pages, so navigate through the history.
      component: () => (
        <button type="button" onClick={() => history.push("/second")}>
          {"Second page"}
        </button>
      ),
    });
    const secondPage = createRoute({
      getParentRoute: () => rootRoute,
      path: "/second",
      component: () => <h1>{"Second page"}</h1>,
    });
    return {
      client: seeded,
      router: createRouter({
        routeTree: rootRoute.addChildren([firstPage, secondPage]),
        history,
        context: {},
      }),
    };
  });
  return (
    <QueryClientProvider client={client}>
      <Suspense fallback={null}>
        <RouterProvider router={router} />
      </Suspense>
    </QueryClientProvider>
  );
}

/**
 * The MUI page app bar with its Language entry, as the JSP, Inventory, Gallery and Apps pages render it. Pass a query
 * client to share it with another React root on the page.
 */
export function MuiLanguageMenuStory({
  queryClient: shared,
  reload,
}: {
  queryClient?: QueryClient;
  reload?: () => void;
}) {
  const [queryClient] = useState(() => shared ?? storyQueryClient());
  return (
    <StyledEngineProvider injectFirst>
      <ThemeProvider theme={createAccentedTheme(testAccentColor)}>
        <QueryClientProvider client={queryClient}>
          <MuiLanguageChoice reload={reload}>
            {(languageMenu) => (
              <MuiAppBar variant="page" currentPage="workspace" accessibilityTips={{}} languageMenu={languageMenu} />
            )}
          </MuiLanguageChoice>
          <main>
            <article>{"Some content here to test the app bar."}</article>
          </main>
        </QueryClientProvider>
      </ThemeProvider>
    </StyledEngineProvider>
  );
}
