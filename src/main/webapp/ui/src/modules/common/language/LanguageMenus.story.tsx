import { ThemeProvider } from "@mui/material/styles";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  Outlet,
  RouterProvider,
} from "@tanstack/react-router";
import { Suspense, useState } from "react";
import testAccentColor from "@/__tests__/accentColor.json";
import createAccentedTheme from "@/accentedTheme";
import MuiAppBar from "@/components/AppBar";
import { ensureApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import AuthenticatedAppBar from "@/modules/common/app/AppBar";
import { seedAppBarQueries } from "@/modules/common/app/AppBar.story";
import { BaseUiLanguageNotChanged, useBaseUiLanguageMenu } from "./BaseUiLanguageMenu";
import { MuiLanguageChoice } from "./MuiLanguageMenu";
import { LanguageChoiceProvider } from "./useLanguageChoice";

ensureApiV2TokenProvider();

function storyQueryClient() {
  return new QueryClient({ defaultOptions: { queries: { retry: false } } });
}

function BaseUiShell() {
  const languageMenu = useBaseUiLanguageMenu();
  return (
    <LanguageChoiceProvider>
      <AuthenticatedAppBar currentPage="workspace" languageMenu={languageMenu} />
      <BaseUiLanguageNotChanged />
      <main>
        <Outlet />
      </main>
    </LanguageChoiceProvider>
  );
}

/**
 * The Base UI app bar with its Language entry, as AppShell renders it, on two in-app pages. Pass a query client to
 * keep its cache across a remount (an in-app navigation keeps it; a full page load does not).
 */
export function BaseUiLanguageMenuStory({ queryClient }: { queryClient?: QueryClient }) {
  const [{ client, router }] = useState(() => {
    const seeded = queryClient ?? storyQueryClient();
    seedAppBarQueries(seeded);
    const history = createMemoryHistory({ initialEntries: ["/"] });
    const rootRoute = createRootRoute({ component: BaseUiShell });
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

/** The MUI page app bar with its Language entry, as the JSP, Inventory, Gallery and Apps pages render it. */
export function MuiLanguageMenuStory() {
  const [queryClient] = useState(storyQueryClient);
  return (
    <div style={{ margin: 0, padding: 0 }}>
      <StyledEngineProvider injectFirst>
        <ThemeProvider theme={createAccentedTheme(testAccentColor)}>
          <QueryClientProvider client={queryClient}>
            <MuiLanguageChoice>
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
    </div>
  );
}
