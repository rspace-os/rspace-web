import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { incrementFacts } from "@/modules/booking/configuration/incrementFacts";
import { openingHoursFacts } from "@/modules/booking/configuration/openingHoursFacts";
import { useBookingTimeFormat } from "@/modules/booking/domain/bookingDisplayPreferences";
import { bookingDateTimeLocale, formatDurationMinutes } from "@/modules/booking/domain/bookingTime";
import { InlineFieldGroup, inlineFieldRowClassName } from "@/modules/common/collection-form/InlineFieldGroup";
import type { BookingConfiguration } from "./bookingConfiguration";

export function BookableItemRulesReadOut({ configuration }: { configuration: BookingConfiguration }) {
  const { t } = useTranslation("booking");
  const timeFormat = useBookingTimeFormat();
  const facts: Array<[string, ReactNode]> = [
    [t("bookableItemDetails.fields.timezone"), configuration.timezone],
    ...openingHoursFacts(configuration, t, bookingDateTimeLocale(timeFormat)),
    ...incrementFacts(configuration, t),
    [
      t("bookableItemDetails.fields.maximumDuration"),
      configuration.maxBookingDurationMinutes === 0
        ? t("bookableItemDetails.unlimited")
        : formatDurationMinutes(configuration.maxBookingDurationMinutes),
    ],
    [t("bookableItemDetails.fields.bufferBefore"), formatDurationMinutes(configuration.bufferBeforeMinutes)],
    [t("bookableItemDetails.fields.bufferAfter"), formatDurationMinutes(configuration.bufferAfterMinutes)],
    [
      t("bookableItemDetails.fields.doubleBooking"),
      configuration.allowDoubleBooking ? t("bookableItemDetails.yes") : t("bookableItemDetails.no"),
    ],
  ];

  return (
    <InlineFieldGroup render={<dl />}>
      {facts.map(([label, value]) => (
        <div className={inlineFieldRowClassName} key={label}>
          <dt className="font-medium">{label}</dt>
          <dd>{value}</dd>
        </div>
      ))}
    </InlineFieldGroup>
  );
}
