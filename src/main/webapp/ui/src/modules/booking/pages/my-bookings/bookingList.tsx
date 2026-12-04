import type { ReactNode } from "react";
import { BookableItemName } from "@/modules/booking/components/BookableItemName";
import { BookingInstrumentTimeTooltip } from "@/modules/booking/components/BookingInstrumentTimeTooltip";
import { bookingRelationshipSources } from "@/modules/booking/domain/bookingRelationshipSource";
import { assertApiV2Selected } from "@/modules/common/api/v2/apiV2Selected";
import type { BookingsRead } from "@/modules/common/api/v2/generated/models/bookingsRead";
import type { CollectionConfig } from "@/modules/common/collection/config";
import i18n from "@/modules/common/i18n";
import type { ApiV2Row } from "@/modules/common/table-list/api-v2/requestParams";
import { tableViewDescriptor } from "@/modules/common/table-list/persistence";
import { InventoryItem } from "@/modules/common/ui/inventory-item";
import { UnknownItem } from "@/modules/common/ui/unknown-item";
import { type BookingListDocument, mapBookingListDocument } from "../../domain/booking";

function dateTime(value: BookingListDocument["start"], timeZone: string, instrumentTimeZone: string | null): ReactNode {
  return (
    <BookingInstrumentTimeTooltip start={value} displayTimeZone={timeZone} instrumentTimeZone={instrumentTimeZone}>
      <time dateTime={value.toString()}>
        {new Intl.DateTimeFormat(i18n.language, { dateStyle: "medium", timeStyle: "short", timeZone }).format(
          value.epochMilliseconds,
        )}
      </time>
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

const slug = "my-bookings";
const defaultColumns = ["target", "start", "end", "purpose"] as const;

/** The My Bookings table's persisted view, shared by its hook and its route. */
export const myBookingsTable = tableViewDescriptor({ slug, defaultColumns }, "issue", {
  parameterPrefix: "my-bookings",
  tableId: "booking-my-bookings",
});

export function bookingListConfig(timeZone: string): CollectionConfig<BookingListDocument, "id", "target", BookingRow> {
  return {
    slug,
    relationshipSources: bookingRelationshipSources,
    idField: "id",
    useAsTitle: "target",
    labels: {
      singularKey: "booking:myBookings.singular",
      pluralKey: "booking:myBookings.plural",
    },
    defaultColumns,
    defaultSort: [
      { field: "start", direction: "asc" },
      { field: "id", direction: "asc" },
    ],
    listSearchableFields: ["target.name", "target.globalId", "purpose"],
    fields: [
      { name: "id", type: "number", labelKey: "booking:myBookings.fields.id", list: false },
      {
        name: "kind",
        type: "select",
        options: ["BOOKING", "MAINTENANCE"],
        labelKey: "booking:myBookings.fields.kind",
        list: false,
      },
      {
        name: "target",
        type: "relationship",
        relationTo: "instruments",
        hasMany: false,
        labelKey: "booking:myBookings.fields.target",
        list: {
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
                globalId={row.target.globalId}
                href={row.canViewConfiguration ? `/globalId/${row.target.globalId}` : undefined}
                idLinkLabel={
                  row.canViewConfiguration
                    ? i18n.t("common:tableList.filters.openRecord", { globalId: row.target.globalId })
                    : undefined
                }
                compact
                size="xs"
                className="p-0"
              />
            ) : (
              <UnknownItem size="xs" className="p-0" />
            ),
        },
      },
      {
        name: "start",
        type: "dateTime",
        labelKey: "booking:myBookings.fields.start",
        list: { renderCell: ({ row }) => dateTime(row.start, timeZone, row.timezone) },
      },
      {
        name: "end",
        type: "dateTime",
        labelKey: "booking:myBookings.fields.end",
        list: { renderCell: ({ row }) => dateTime(row.end, timeZone, row.timezone) },
      },
      {
        name: "purpose",
        type: "text",
        labelKey: "booking:myBookings.fields.purpose",
      },
      { name: "timezone", type: "text", labelKey: "booking:myBookings.fields.timezone", list: false },
    ],
  } satisfies CollectionConfig<BookingListDocument, "id", "target", BookingRow>;
}
