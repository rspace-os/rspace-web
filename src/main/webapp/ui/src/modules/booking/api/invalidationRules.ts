import type { CrossResourceInvalidationRule } from "@/modules/common/api/v2/crossResourceInvalidation";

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
