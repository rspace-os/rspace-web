import { useQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { useMemo } from "react";
import { useTranslation } from "react-i18next";
import { BookingInstrumentTimeTooltip } from "@/modules/booking/components/BookingInstrumentTimeTooltip";
import type { Booking } from "@/modules/booking/domain/booking";
import { useBookingTimeFormat } from "@/modules/booking/domain/bookingDisplayPreferences";
import { formatBookingPeriod } from "@/modules/booking/domain/bookingTime";
import type { CollectionConfig, CollectionTranslationKey } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { useTableList } from "@/modules/common/table-list/hooks/useTableList";
import { TableList, type TableListRowActions } from "@/modules/common/table-list/TableList";
import { Button, buttonVariants } from "@/modules/common/ui/button";
import { Empty, EmptyDescription, EmptyHeader, EmptyTitle } from "@/modules/common/ui/empty";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/modules/common/ui/tooltip";
import { UserBadge } from "@/modules/common/ui/user-badge";
import { type BookingEventPeriod, bookableItemEventsQueryKey, fetchBookableItemEvents } from "./bookableItemEvents";

export type BookingEventListProps = {
  globalId: string;
  timezone: string;
  period: BookingEventPeriod;
  cutoff: string;
};

export function BookingEventList(props: BookingEventListProps) {
  return <BookingEventTable {...props} key={`${props.globalId}:${props.period}:${props.cutoff}`} />;
}

function BookingEventTable({ globalId, timezone, period, cutoff }: BookingEventListProps) {
  const { t, i18n } = useTranslation("booking");
  const timeFormat = useBookingTimeFormat();
  const { t: commonT } = useTranslation("common");
  // Keeps the config's identity, so the table does not rebuild its column definitions on every render.
  const config = useMemo(
    () =>
      resolveCollectionConfig({
        slug: `bookable-item-${period}-events`,
        idField: "id",
        useAsTitle: "kind",
        defaultColumns: ["start", "kind", "bookedBy", "purpose"],
        pagination: { defaultLimit: 10, limits: [10] },
        labels: {
          singularKey: "booking:calendar.event" satisfies CollectionTranslationKey,
          pluralKey:
            period === "upcoming" ? "booking:bookableItemDetails.upcoming" : "booking:bookableItemDetails.past",
        },
        fields: [
          {
            name: "id",
            type: "number",
            labelKey: "booking:calendar.fields.id" satisfies CollectionTranslationKey,
            list: false,
          },
          {
            name: "start",
            type: "dateTime",
            labelKey: "booking:bookings.form.time" satisfies CollectionTranslationKey,
            list: {
              width: 200,
              minWidth: 200,
              dependencies: ["end"],
              renderCell: ({ row }) => (
                <BookingInstrumentTimeTooltip
                  start={row.start}
                  end={row.end}
                  displayTimeZone={timezone}
                  instrumentTimeZone={row.timezone}
                >
                  <time dateTime={row.start.toString()} className="whitespace-normal">
                    {formatBookingPeriod(row.start, row.end, timezone, undefined, timeFormat)}
                  </time>
                </BookingInstrumentTimeTooltip>
              ),
            },
          },
          {
            name: "end",
            type: "dateTime",
            labelKey: "booking:myBookings.fields.end" satisfies CollectionTranslationKey,
            list: false,
          },
          {
            name: "kind",
            type: "text",
            labelKey: "booking:bookableItemDetails.events.kind" satisfies CollectionTranslationKey,
            list: {
              width: 120,
              renderCell: ({ row }) =>
                row.kind === "MAINTENANCE" ? t("bookings.form.typeBlockout") : t("bookings.form.typeBooking"),
            },
          },
          {
            name: "bookedBy",
            type: "text",
            nullable: true,
            labelKey: "booking:bookableItemDetails.events.actor" satisfies CollectionTranslationKey,
            list: {
              width: 160,
              renderCell: ({ row }) => {
                if (row.kind === "MAINTENANCE") {
                  return row.createdBy ? <UserBadge name={row.createdBy} /> : t("bookings.maintenanceLabel");
                }
                return row.privacy === "busy" || row.bookedBy === null ? (
                  t("bookableItemDetails.events.busy")
                ) : (
                  <UserBadge name={row.bookedBy} />
                );
              },
            },
          },
          {
            name: "createdBy",
            type: "text",
            nullable: true,
            labelKey: "booking:bookableItemDetails.events.actor" satisfies CollectionTranslationKey,
            list: false,
          },
          {
            name: "purpose",
            type: "text",
            nullable: true,
            labelKey: "booking:bookableItemDetails.events.purpose" satisfies CollectionTranslationKey,
            list: {
              widthMode: "fill",
              renderCell: ({ row }) =>
                (row.kind === "MAINTENANCE" || row.privacy === "full") && row.purpose ? (
                  <Tooltip>
                    <TooltipTrigger
                      render={
                        <button
                          type="button"
                          className="block min-w-24 text-left whitespace-normal outline-none focus-visible:ring-2 focus-visible:ring-ring"
                        />
                      }
                    >
                      <span className="line-clamp-2 break-words">{row.purpose}</span>
                    </TooltipTrigger>
                    <TooltipContent role="tooltip">{row.purpose}</TooltipContent>
                  </Tooltip>
                ) : null,
            },
          },
        ],
      } satisfies CollectionConfig<Booking>),
    [i18n.language, period, t, timeFormat, timezone],
  );
  const queryPrefix = bookableItemEventsQueryKey({ globalId, period, cutoff, page: 0, limit: 1, totals: true });
  // Plain useQuery: the optional total only labels pagination; the table owns loading and errors.
  const totals = useQuery({
    queryKey: [...queryPrefix, "bookableItemEventTotals"],
    staleTime: Infinity,
    retry: false,
    queryFn: async ({ signal }) => {
      const result = await fetchBookableItemEvents({
        globalId,
        period,
        cutoff,
        page: 0,
        limit: 1,

        signal,
        totals: true,
      });
      if (result.totalDocs === undefined) throw new Error("Booking totals response omitted totalDocs");
      return result.totalDocs;
    },
  });
  const table = useTableList<Booking>({
    config,
    dataSource: {
      type: "remote",
      queryKey: (state) => [
        ...bookableItemEventsQueryKey({
          globalId,
          period,
          cutoff,
          page: state.page.pageIndex,
          limit: state.page.pageSize,
        }),
        "bookableItemEventList",
      ],
      fetch: async (state, { signal }) => {
        const result = await fetchBookableItemEvents({
          globalId,
          period,
          cutoff,
          page: state.page.pageIndex,
          limit: state.page.pageSize,

          signal,
        });
        return { rows: result.docs, hasNextPage: result.hasNextPage };
      },
      keepPreviousData: true,
      retry: false,
    },
    features: { filtering: false, sorting: false, columns: false },
    reserveEmptyRows: false,
  });
  const rowActions = useMemo<TableListRowActions<Booking>>(
    () => ({
      id: "actions",
      label: t("calendar.actions.label"),
      widthMode: "content",
      renderCell: ({ row }) => (
        <div className="flex gap-2">
          {row.privacy === "full" ? (
            <Link
              className={buttonVariants({ size: "sm", variant: "outline" })}
              to="/booking/calendar/bookings/$id"
              params={{ id: String(row.id) }}
            >
              {t("calendar.actions.viewDetails")}
            </Link>
          ) : null}
          {row.canEdit ? (
            <Link
              className={buttonVariants({ size: "sm" })}
              to="/booking/calendar/bookings/$id/edit"
              params={{ id: String(row.id) }}
            >
              {t("bookableItemDetails.events.edit")}
            </Link>
          ) : null}
        </div>
      ),
      renderInteraction: () => null,
    }),
    [t],
  );

  if (table.tableProps.status === "error") {
    return (
      <Empty className="border">
        <EmptyHeader>
          <EmptyTitle>{t("bookableItemDetails.events.error.title")}</EmptyTitle>
          <EmptyDescription>{t("bookableItemDetails.events.error.description")}</EmptyDescription>
        </EmptyHeader>
        <Button type="button" variant="outline" onClick={() => void table.refetch()}>
          {commonT("actions.retry")}
        </Button>
      </Empty>
    );
  }

  return (
    <TableList
      {...table.tableProps}
      features={{
        ...table.tableProps.features,
        pagination:
          table.tableProps.features.pagination === false
            ? false
            : { ...table.tableProps.features.pagination, rowCount: totals.data },
      }}
      hideHeader
      emptyDescription={t("bookableItemDetails.events.empty")}
      presentations={{ table: "all", cards: false }}
      stickyActions="always"
      rowActions={rowActions}
    />
  );
}
