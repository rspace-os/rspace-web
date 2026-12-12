import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { BookableItemName } from "@/modules/booking/components/BookableItemName";
import { BookingInstrumentTimeTooltip } from "@/modules/booking/components/BookingInstrumentTimeTooltip";
import { bookingRelationshipSources } from "@/modules/booking/domain/bookingRelationshipSource";
import { type BookingTimeFormat, formatBookingDateTime } from "@/modules/booking/domain/bookingTime";
import { assertApiV2Selected } from "@/modules/common/api/v2/apiV2Selected";
import type { BookingsRead } from "@/modules/common/api/v2/generated/models/bookingsRead";
import type { CollectionConfig, CollectionTranslationKey } from "@/modules/common/collection/config";
import i18n from "@/modules/common/i18n";
import type { ApiV2Row } from "@/modules/common/table-list/api-v2/requestParams";
import { tableViewDescriptor } from "@/modules/common/table-list/persistence";
import { Badge } from "@/modules/common/ui/badge";
import { InventoryItem } from "@/modules/common/ui/inventory-item";
import { UnknownItem } from "@/modules/common/ui/unknown-item";
import { type BookingListDocument, mapBookingListDocument } from "../../domain/booking";

function dateTime(
  value: BookingListDocument["start"],
  timeZone: string,
  instrumentTimeZone: string | null,
  timeFormat: BookingTimeFormat,
): ReactNode {
  return (
    <BookingInstrumentTimeTooltip start={value} displayTimeZone={timeZone} instrumentTimeZone={instrumentTimeZone}>
      {/* On a clock-change day the offset tells the two occurrences of a repeated hour apart. */}
      <time dateTime={value.toString()}>{formatBookingDateTime(value, timeZone, i18n.language, timeFormat)}</time>
    </BookingInstrumentTimeTooltip>
  );
}

/** The fields every My Bookings row carries. */
export const projection = {
  fixed: [
    "id",
    "version",
    "target",
    "requester",
    "canViewConfiguration",
    "timezone",
    "start",
    "end",
    "state",
    "privacy",
    "purpose",
    "canEdit",
    "canCancel",
    "bookedBy",
    "createdAt",
    "updatedAt",
  ],
} as const;
/** Rows carry the fixed projection, so its guaranteed fields are asserted before mapping. */
export function mapProjectedBooking(document: BookingsRead) {
  assertApiV2Selected("bookings", document, projection.fixed);
  return mapBookingListDocument(document);
}

/** One My Bookings row: the fixed projection's fields are always present. */
export type BookingRow = ApiV2Row<BookingListDocument, "id", "target", typeof projection>;

function BookingStateBadge({ state }: { state: BookingListDocument["state"] }) {
  const { t } = useTranslation("booking");
  return state === "CANCELLED" ? (
    <Badge variant="outline" className="text-muted-foreground">
      {t("bookings.details.cancelled")}
    </Badge>
  ) : (
    <Badge variant="secondary">{t("bookings.details.confirmed")}</Badge>
  );
}

const slug = "my-bookings";
const defaultColumns = ["target", "state", "start", "end", "purpose"] as const;

/** The My Bookings table's persisted view, shared by its hook and its route. */
export const myBookingsTable = tableViewDescriptor({ slug, defaultColumns }, "issue", {
  parameterPrefix: "my-bookings",
  tableId: "booking-my-bookings",
});

export function bookingListConfig(
  timeZone: string,
  timeFormat: BookingTimeFormat,
): CollectionConfig<BookingListDocument, "id", "target", BookingRow> {
  return {
    slug,
    relationshipSources: bookingRelationshipSources,
    idField: "id",
    useAsTitle: "target",
    labels: {
      singularKey: "booking:myBookings.singular" satisfies CollectionTranslationKey,
      pluralKey: "booking:myBookings.plural" satisfies CollectionTranslationKey,
    },
    defaultColumns,
    defaultSort: [
      { field: "start", direction: "asc" },
      { field: "id", direction: "asc" },
    ],
    listSearchableFields: ["target.name", "target.globalId", "purpose"],
    fields: [
      {
        name: "id",
        type: "number",
        labelKey: "booking:myBookings.fields.id" satisfies CollectionTranslationKey,
        list: false,
      },
      {
        name: "kind",
        type: "select",
        options: [
          {
            value: "BOOKING",
            get label() {
              return i18n.t("booking:bookings.form.typeBooking");
            },
          },
          {
            value: "MAINTENANCE",
            get label() {
              return i18n.t("booking:bookings.form.typeBlockout");
            },
          },
        ],
        labelKey: "booking:myBookings.fields.kind" satisfies CollectionTranslationKey,
        list: false,
      },
      {
        name: "target",
        type: "relationship",
        relationTo: "instruments",
        hasMany: false,
        labelKey: "booking:myBookings.fields.target" satisfies CollectionTranslationKey,
        list: {
          // The item name identifies the row, so it gets the width the other columns can spare.
          width: 260,
          minWidth: 200,
          renderCell: ({ row }) =>
            row.target ? (
              <InventoryItem
                name={
                  row.canViewConfiguration ? (
                    <BookableItemName name={row.target.value.name} globalId={row.target.globalId} />
                  ) : (
                    row.target.value.name
                  )
                }
                nameTitle={row.target.value.name}
                globalId={row.target.globalId}
                href={row.canViewConfiguration ? `/globalId/${row.target.globalId}` : undefined}
                idLinkLabel={
                  row.canViewConfiguration
                    ? i18n.t("common:tableList.filters.openRecord", { globalId: row.target.globalId })
                    : undefined
                }
                compact
                compactIdPlacement="below"
                size="xs"
                className={row.state === "CANCELLED" ? "p-0 text-muted-foreground" : "p-0"}
              />
            ) : (
              <UnknownItem size="xs" className="p-0" />
            ),
        },
      },
      {
        name: "state",
        type: "select",
        options: [
          {
            value: "CONFIRMED",
            get label() {
              return i18n.t("booking:bookings.details.confirmed");
            },
          },
          {
            value: "CANCELLED",
            get label() {
              return i18n.t("booking:bookings.details.cancelled");
            },
          },
        ],
        labelKey: "booking:myBookings.fields.state" satisfies CollectionTranslationKey,
        list: { width: 120, renderCell: ({ row }) => <BookingStateBadge state={row.state} /> },
      },
      {
        name: "start",
        type: "dateTime",
        labelKey: "booking:myBookings.fields.start" satisfies CollectionTranslationKey,
        // Fits a medium date with a 12-hour time ("Sep 30, 2026, 10:00 AM"); the defaults total 1100px so the table fits the 1120px content column at 1440px.
        list: {
          width: 185,
          minWidth: 180,
          renderCell: ({ row }) => dateTime(row.start, timeZone, row.timezone, timeFormat),
        },
      },
      {
        name: "end",
        type: "dateTime",
        labelKey: "booking:myBookings.fields.end" satisfies CollectionTranslationKey,
        // Fits a medium date with a 12-hour time ("Sep 30, 2026, 10:00 AM"); the defaults total 1100px so the table fits the 1120px content column at 1440px.
        list: {
          width: 185,
          minWidth: 180,
          renderCell: ({ row }) => dateTime(row.end, timeZone, row.timezone, timeFormat),
        },
      },
      {
        name: "purpose",
        type: "text",
        labelKey: "booking:myBookings.fields.purpose" satisfies CollectionTranslationKey,
      },
      {
        name: "timezone",
        type: "text",
        labelKey: "booking:myBookings.fields.timezone" satisfies CollectionTranslationKey,
        list: false,
      },
    ],
  } satisfies CollectionConfig<BookingListDocument, "id", "target", BookingRow>;
}
