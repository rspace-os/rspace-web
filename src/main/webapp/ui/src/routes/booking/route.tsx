import { createFileRoute } from "@tanstack/react-router";
import { Suspense } from "react";
import BookingPage from "@/modules/booking/pages/BookingPage";
import { BookingSidebar } from "@/modules/booking/pages/BookingSidebar";
import { BookingSidebarSkeleton } from "@/modules/booking/pages/BookingSidebarSkeleton";
import { requireBookingEnabled } from "@/modules/booking/pages/bookingFeatureGate";
import type { AppBarRouteContext } from "@/modules/common/app/AppShell";
import i18n from "@/modules/common/i18n";
import { ViewportLoadingSpinner } from "@/modules/common/ui/spinner";

export const Route = createFileRoute("/booking")({
  // Gates the whole section, sidebar included: the Booking sidebar also fetches booking preferences.
  beforeLoad: async ({ context }) => {
    await requireBookingEnabled(context.queryClient);
    return {
      appBar: { currentPage: "booking" },
      sidebar: () => (
        <Suspense fallback={<BookingSidebarSkeleton />}>
          <BookingSidebar />
        </Suspense>
      ),
    } satisfies AppBarRouteContext;
  },
  pendingComponent: ViewportLoadingSpinner,
  head: () => ({
    meta: [
      {
        title: i18n.t("common:pageTitles.withProduct", {
          pageTitle: i18n.t("common:appBar.sections.booking.title"),
        }),
      },
    ],
  }),
  component: BookingPage,
});
