import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { openingHoursFacts } from "@/modules/booking/configuration/openingHoursFacts";
import { useBookingTimeFormat } from "@/modules/booking/domain/bookingDisplayPreferences";
import { bookingDateTimeLocale } from "@/modules/booking/domain/bookingTime";
import { InlineFieldGroup, inlineFieldRowClassName } from "@/modules/common/collection-form/InlineFieldGroup";
import type { BookingConfiguration } from "./bookingConfiguration";

export function BookableItemRulesReadOut({ configuration }: { configuration: BookingConfiguration }) {
  const { t } = useTranslation("booking");
  const timeFormat = useBookingTimeFormat();
  const facts: Array<[string, ReactNode]> = [
    [t("bookableItemDetails.fields.timezone"), configuration.timezone],
    ...openingHoursFacts(configuration, t, bookingDateTimeLocale(timeFormat)),
    [
      t("bookableItemDetails.fields.granularity"),
      t("bookableItemDetails.minutes", { count: configuration.slotGranularityMinutes }),
    ],
    [
      t("bookableItemDetails.fields.maximumDuration"),
      configuration.maxBookingDurationMinutes === 0
        ? t("bookableItemDetails.unlimited")
        : t("bookableItemDetails.minutes", { count: configuration.maxBookingDurationMinutes }),
    ],
    [
      t("bookableItemDetails.fields.bufferBefore"),
      t("bookableItemDetails.minutes", { count: configuration.bufferBeforeMinutes }),
    ],
    [
      t("bookableItemDetails.fields.bufferAfter"),
      t("bookableItemDetails.minutes", { count: configuration.bufferAfterMinutes }),
    ],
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
