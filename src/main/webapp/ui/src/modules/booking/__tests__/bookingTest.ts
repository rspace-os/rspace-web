import { uiTest } from "@/__tests__/e2e/fixtures/ui";
import { BookableItemsFilterPage } from "./pageObjects/BookableItemsFilterPage";

type BookingPageFixtures = {
  pageBookableItemsFilter: BookableItemsFilterPage;
};

/** Booking page objects, kept out of the shared `uiTest` fixture. */
export const bookingTest = uiTest.extend<BookingPageFixtures>({
  pageBookableItemsFilter: async ({ page }, use) => use(new BookableItemsFilterPage(page)),
});
