import { uiTest } from "@/__tests__/e2e/fixtures/ui";
import { AllBookableItemsFilterPage } from "./pageObjects/AllBookableItemsFilterPage";

type BookingPageFixtures = {
  pageAllBookableItemsFilter: AllBookableItemsFilterPage;
};

/** Booking page objects, kept out of the shared `uiTest` fixture. */
export const bookingTest = uiTest.extend<BookingPageFixtures>({
  pageAllBookableItemsFilter: async ({ page }, use) => use(new AllBookableItemsFilterPage(page)),
});
