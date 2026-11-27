import type {
  ApiV2OperationId,
  CrossResourceInvalidationRule,
} from "@/modules/common/api/v2/crossResourceInvalidation";

/** Mutations that change which items can be booked and when. */
const availabilityChangingMutations: readonly ApiV2OperationId[] = [
  "createBooking",
  "updateBooking",
  "createBookingConfiguration",
  "updateBookingConfiguration",
  "deleteBookingConfiguration",
  "createManyBookingConfigurations",
  "updateManyBookingConfigurations",
  "deleteManyBookingConfigurations",
  "replaceBookingConfigurationAccess",
  "leaveBookingConfigurationAccess",
];

const sharedMutations1: readonly ApiV2OperationId[] = [
  "createBookingCalendarSubscription",
  "rotateBookingCalendarSubscription",
  "revokeBookingCalendarSubscription",
  "updateBookingConfiguration",
  "deleteBookingConfiguration",
];

// The item popover owns subscription status updates/refetches to preserve response ETags.
export const bookingInvalidationRules: readonly CrossResourceInvalidationRule[] = [
  {
    onMutations: ["replaceMyBookingPreferences", "resetMyBookingPreferences"],
    invalidates: [{ query: "getMyBookingPreferences" }],
  },
  {
    onMutations: ["patchAdminBookingSettings"],
    invalidates: [
      { query: "getBookingSettings" },
      { query: "getAdminBookingSettings" },
      { query: "getMyBookingPreferences" },
    ],
  },
  {
    onMutations: availabilityChangingMutations,
    invalidates: [{ query: "searchBookingCatalogue" }, { query: "searchBookingCatalogueLocations" }],
  },
  {
    onMutations: ["deleteBookingConfiguration", "updateBookingConfiguration"],
    invalidates: [{ query: "listBookings" }, { query: "countBookings" }],
  },
  {
    onMutations: [
      "createUserBookingCalendarSubscription",
      "rotateUserBookingCalendarSubscription",
      "revokeUserBookingCalendarSubscription",
    ],
    invalidates: [{ query: "getUserBookingCalendarSubscription" }],
  },
  {
    onMutations: ["updateBookingConfiguration", "deleteBookingConfiguration"],
    invalidates: [{ query: "getBookingCalendarSubscription", params: ["id"] }],
  },
  {
    onMutations: sharedMutations1,
    invalidates: [{ query: "listMyBookableItemCalendarSubscriptions" }],
  },
  {
    onMutations: availabilityChangingMutations,
    invalidates: [{ query: "searchCalendarEvents" }, { query: "searchCalendarCatalogue" }],
  },
  {
    onMutations: sharedMutations1,
    invalidates: [{ query: "listMyBookableItemCalendarSubscriptions" }],
  },
  {
    onMutations: availabilityChangingMutations,
    invalidates: [{ query: "countBookingCatalogueAvailability" }],
  },
  {
    onMutations: [
      "createBookingConfiguration",
      "updateBookingConfiguration",
      "deleteBookingConfiguration",
      "createManyBookingConfigurations",
      "updateManyBookingConfigurations",
      "deleteManyBookingConfigurations",
    ],
    invalidates: [{ query: "searchBookingConfigurationTargets" }],
  },
];
