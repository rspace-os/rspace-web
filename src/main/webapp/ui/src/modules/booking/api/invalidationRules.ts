import type { CrossResourceInvalidationRule } from "@/modules/common/api/v2/crossResourceInvalidation";

export const bookingInvalidationRules: readonly CrossResourceInvalidationRule[] = [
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
