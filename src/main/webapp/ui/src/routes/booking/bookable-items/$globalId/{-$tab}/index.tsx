import { createFileRoute, redirect } from "@tanstack/react-router";
import BookableItemPage from "@/modules/booking/pages/bookable-items/BookableItemPage";
import { bookingConfigurationTargetQuery } from "@/modules/booking/pages/bookable-items/bookingConfigurationApi";
import {
  bookableItemParams,
  bookableItemSearch,
  isBookableItemTabHidden,
} from "@/modules/booking/pages/bookable-items/search";

export const Route = createFileRoute("/booking/bookable-items/$globalId/{-$tab}/")({
  params: bookableItemParams,
  validateSearch: bookableItemSearch,
  staticData: { bookingNoticeHost: "item-detail" },
  beforeLoad: async ({ context, params, search }) => {
    if (await isBookableItemTabHidden(context.queryClient, params.globalId, params.tab)) {
      throw redirect({
        to: "/booking/bookable-items/$globalId/{-$tab}",
        params: { globalId: params.globalId, tab: undefined },
        search,
        replace: true,
      });
    }
  },
  loader: ({ context, params }) => {
    void context.queryClient.ensureQueryData(bookingConfigurationTargetQuery(params.globalId)).catch(() => undefined);
  },
  component: BookableItemPage,
});
