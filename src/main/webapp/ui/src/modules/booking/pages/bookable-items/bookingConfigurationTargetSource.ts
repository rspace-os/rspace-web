import { normaliseInstrumentGlobalId } from "@/modules/booking/domain/instrumentGlobalId";
import { BookingConfigurationTargetSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { withoutDecoding } from "@/modules/common/api/v2/withDecoded";
import { parseOrThrow } from "@/modules/common/queries/parseOrThrow";
import type { RelationshipSource } from "@/modules/common/relationship-picker/sources";
import { instrumentRelationshipOption } from "@/modules/inventory/instrumentRelationshipSource";
import { MINIMUM_TARGET_QUERY_LENGTH, searchBookingTargets } from "./bookingConfigurationApi";

/** Instruments that can still get a booking configuration, keyed by their canonical `IN<n>` global ID. */
export const bookingConfigurationTargetSource: RelationshipSource = {
  id: "booking-configuration-targets",
  globalIdPrefix: "IN",
  normalizeValue: normaliseInstrumentGlobalId,
  search: (term, signal) =>
    term.trim().length > 0 && term.trim().length < MINIMUM_TARGET_QUERY_LENGTH
      ? Promise.resolve([])
      : searchBookingTargets(normaliseInstrumentGlobalId(term) ?? term, signal),
  batchSize: 1,
  resolveMany: async (values, signal) =>
    Object.fromEntries(
      await Promise.all(
        values.map(async (value) => {
          const targets = await searchBookingTargets(value, signal);
          return [value, targets.find((target) => target.globalId === value) ?? null];
        }),
      ),
    ),
  ownsValue: (value) => normaliseInstrumentGlobalId(value) !== null,
  toOption: (document, context) => {
    const instrument = parseOrThrow(withoutDecoding(BookingConfigurationTargetSchema), document);
    if (
      instrument.globalId === undefined ||
      instrument.name === undefined ||
      instrument.id === undefined ||
      instrument.deleted !== false
    )
      throw new Error("Booking target identity is missing");
    return instrumentRelationshipOption(instrument, context);
  },
};
