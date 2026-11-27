import { uiTest } from "@/__tests__/e2e/fixtures/ui";
import { AllBookableItemsFilterPage } from "./pageObjects/AllBookableItemsFilterPage";
import { BookableItemPage } from "./pageObjects/BookableItemPage";
import { CreateBookingPage } from "./pageObjects/CreateBookingPage";
import { MyBookingsPage } from "./pageObjects/MyBookingsPage";

type BookingPageFixtures = {
  pageAllBookableItemsFilter: AllBookableItemsFilterPage;
  pageBookableItem: BookableItemPage;
  pageCreateBooking: CreateBookingPage;
  pageMyBookings: MyBookingsPage;
};

/** Booking page objects, kept out of the shared `uiTest` fixture. */
export const bookingTest = uiTest.extend<BookingPageFixtures>({
  pageAllBookableItemsFilter: async ({ page }, use) => use(new AllBookableItemsFilterPage(page)),
  pageBookableItem: async ({ page }, use) => use(new BookableItemPage(page)),
  pageCreateBooking: async ({ page }, use) => use(new CreateBookingPage(page)),
  pageMyBookings: async ({ page }, use) => use(new MyBookingsPage(page)),
});
