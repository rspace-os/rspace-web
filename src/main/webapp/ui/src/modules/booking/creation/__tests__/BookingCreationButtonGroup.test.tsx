import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, it } from "vitest";
import { currentUser } from "@/__tests__/helpers/currentUserFixture";
import { OAUTH_TOKEN } from "@/__tests__/mocks/oauthTokenMocks";
import { DEFAULT_SCHEDULING_SETTINGS } from "@/modules/booking/configuration/schedulingSettingsSchema";
import { getGetCurrentUserQueryKey } from "@/modules/common/api/v2/generated/users/users";
import { BookingCreationButtonGroup } from "../BookingCreationButtonGroup";
import { bookableItemOption } from "../bookableItemOption";
import { BookingCreationStoreProvider, createBookingCreationStore } from "../bookingCreationStore";

it.each([true, false])(
  "uses the item's maintenance capability (%s), without requiring a global role",
  async (allowed) => {
    const user = userEvent.setup();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    queryClient.setQueryData(["rspace.common.auth", "oauthToken"], OAUTH_TOKEN);
    queryClient.setQueryData(getGetCurrentUserQueryKey(), currentUser);
    const store = createBookingCreationStore();
    const target = bookableItemOption({
      id: 7,
      target: { globalId: "IN123", value: { id: 123, name: "Microscope" } },
      timezone: "UTC",
      ...DEFAULT_SCHEDULING_SETTINGS,
      capabilities: { canCreateBlockout: allowed },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <BookingCreationStoreProvider store={store}>
          <BookingCreationButtonGroup ownerId="test" target={target} originHost="item-detail" />
        </BookingCreationStoreProvider>
      </QueryClientProvider>,
    );
    const menu = screen.queryByRole("button", { name: "booking:bookings.actions.moreCreationOptions" });
    if (!allowed) {
      expect(menu).not.toBeInTheDocument();
      return;
    }
    expect(menu).toBeVisible();
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.moreCreationOptions" }));
    await user.click(await screen.findByRole("menuitem", { name: "booking:bookings.actions.newMaintenance" }));
    expect(store.getState().activeCreation).toMatchObject({
      eventKind: "MAINTENANCE",
      originHost: "item-detail",
      target,
    });
  },
);
