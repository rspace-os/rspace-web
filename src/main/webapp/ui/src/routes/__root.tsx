import { createRootRouteWithContext } from "@tanstack/react-router";
import AppShell from "@/modules/common/app/AppShell";
import type { AppRouterContext } from "@/modules/common/app/router";
import { DirtyNavigationProvider } from "@/modules/common/navigation/DirtyNavigationGuard";
import NotFoundPage from "@/modules/common/pages/notFound/NotFoundPage";

export const Route = createRootRouteWithContext<AppRouterContext>()({
  component: () => (
    <DirtyNavigationProvider>
      <AppShell />
    </DirtyNavigationProvider>
  ),
  notFoundComponent: NotFoundPage,
  head: () => ({
    meta: [{ title: "RSpace" }],
  }),
});
