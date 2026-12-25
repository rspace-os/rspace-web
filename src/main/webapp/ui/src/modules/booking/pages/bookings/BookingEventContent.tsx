import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, Outlet, useParams, useRouterState } from "@tanstack/react-router";
import { ArrowLeftIcon } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { BookingCalendarFileButton } from "@/modules/booking/components/BookingCalendarFileButton";
import { useBookableItemConfiguration } from "@/modules/booking/creation/BookableItemPicker";
import { BookingItemInformationCard } from "@/modules/booking/creation/BookingItemInformation";
import { type BookingMutation, BookingUnavailableError, bookingQueryOptions } from "@/modules/booking/domain/booking";
import { useBookingDisplayPreferences } from "@/modules/booking/domain/bookingDisplayPreferences";
import { invalidateBookingRecord } from "@/modules/booking/domain/bookingInvalidation";
import { currentWallClock, formatAgendaPeriod, formatBookingPeriod } from "@/modules/booking/domain/bookingTime";
import {
  BookingLocalNotices,
  createBookingEventNotice,
  useBookingLocalNotices,
} from "@/modules/booking/feedback/BookingNotices";
import { ApiV2Error } from "@/modules/common/api/v2/ApiV2ProblemError";
import { detailColumnsClassName, detailPageClassName } from "@/modules/common/app/detailPageLayout";
import { Alert, AlertDescription } from "@/modules/common/ui/alert";
import { Badge } from "@/modules/common/ui/badge";
import { Button, buttonVariants } from "@/modules/common/ui/button";
import { Empty, EmptyDescription, EmptyHeader, EmptyTitle } from "@/modules/common/ui/empty";
import { InventoryItem, InventoryLocationLink } from "@/modules/common/ui/inventory-item";
import { UnknownItem } from "@/modules/common/ui/unknown-item";
import { BookingEventContext } from "./BookingEventContext";
import { BookingEventSkeleton } from "./BookingEventSkeleton";
import { BookingMetadataAside } from "./BookingMetadataAside";
import { DeleteBookingDialog } from "./DeleteBookingDialog";

const isPermanentBookingError = (error: unknown) =>
  error instanceof BookingUnavailableError ||
  (error instanceof ApiV2Error && error.status !== undefined && error.status >= 400 && error.status < 500);

export function BookingEventContent() {
  const { t } = useTranslation(["booking", "common"]);
  const { id } = useParams({ from: "/booking/calendar/bookings/$id" });
  const pathname = useRouterState({ select: (state) => state.location.pathname });
  const searchStr = useRouterState({ select: (state) => state.location.searchStr });
  const bookingId = Number(id);
  const validBookingId = Number.isSafeInteger(bookingId) && bookingId > 0;
  const preferences = useBookingDisplayPreferences();
  const queryClient = useQueryClient();
  const [announcement, announce] = useState("");
  const localNotices = useBookingLocalNotices();
  const editButtonRef = useRef<HTMLAnchorElement>(null);
  const stateBadgeRef = useRef<HTMLSpanElement>(null);
  const formId = `booking-event-${useId()}`;
  // Plain useQuery: an invalid ID skips the read, and the page's error states own Retry and Return.
  const booking = useQuery({
    ...bookingQueryOptions(validBookingId ? bookingId : undefined),
  });
  useEffect(() => {
    const currentBooking = booking.data;
    if (currentBooking?.state === "CANCELLED") {
      localNotices.dismiss(`booking-${currentBooking.id}`);
    }
  }, [booking.data, localNotices.dismiss]);
  const editing = pathname.endsWith("/edit");
  const bookingItem = useBookableItemConfiguration(
    editing &&
      booking.data?.canEdit &&
      booking.data.state === "CONFIRMED" &&
      booking.data.target &&
      booking.data.timezone
      ? booking.data.target.globalId
      : undefined,
  );

  const returnToMyBookings = (
    <Link className={buttonVariants({ variant: "outline" })} to="/booking/my-bookings" search={{ period: "upcoming" }}>
      {t("bookings.details.returnToMyBookings")}
    </Link>
  );

  // A failed background read keeps the page, and any draft in it, unless the booking itself is gone.
  const unusable = booking.isError && (!booking.data || isPermanentBookingError(booking.error));
  if (!validBookingId || unusable || (!booking.isPending && !booking.data)) {
    const transportFailure = booking.isError && !isPermanentBookingError(booking.error);
    return (
      <main className="p-4 sm:p-8">
        <Empty className="border">
          <EmptyHeader>
            <EmptyTitle>
              {transportFailure ? t("bookings.details.loadFailedTitle") : t("bookings.details.unavailableTitle")}
            </EmptyTitle>
            <EmptyDescription>
              {transportFailure
                ? t("bookings.details.loadFailedDescription")
                : t("bookings.details.unavailableDescription")}
            </EmptyDescription>
          </EmptyHeader>
          <div className="flex gap-2">
            {returnToMyBookings}
            {transportFailure ? (
              <Button type="button" onClick={() => void booking.refetch()}>
                {t("common:actions.retry")}
              </Button>
            ) : null}
          </div>
        </Empty>
      </main>
    );
  }

  if (booking.isPending || !booking.data) {
    return <BookingEventSkeleton />;
  }

  const document = booking.data;
  const target = document.target;
  const canViewItem = document.canViewConfiguration && target !== null;
  const refreshBooking = async () => {
    await invalidateBookingRecord(queryClient, bookingId);
  };
  const eventName = target?.value.name ?? t("common:values.unknownItem");
  const period = formatAgendaPeriod(
    document.start,
    document.end,
    preferences.timeZone,
    undefined,
    preferences.timeFormat,
  );
  const reportBookingUpdated = (event: BookingMutation, itemName: string) => {
    const latestBooking = queryClient.getQueryData(bookingQueryOptions(bookingId).queryKey);
    localNotices.notify(
      createBookingEventNotice({
        event,
        message:
          document.kind === "MAINTENANCE"
            ? t("bookings.feedback.maintenanceUpdated", {
                itemName,
              })
            : t("bookings.feedback.eventUpdated", {
                itemName,
              }),
        timeZone: preferences.timeZone,
        searchStr,
        includeViewDetails: false,
        includeFocusOnCalendar: Boolean(latestBooking?.canViewConfiguration && latestBooking.target),
      }),
    );
  };

  return (
    <main className={detailPageClassName} tabIndex={-1}>
      <BookingLocalNotices
        alerts={
          canViewItem ? localNotices.alerts : localNotices.alerts.map((notice) => ({ ...notice, actions: undefined }))
        }
        onDismiss={localNotices.dismiss}
      />
      {booking.isError ? (
        <Alert variant="destructive">
          <AlertDescription>{t("bookings.details.loadFailedDescription")}</AlertDescription>
          <Button type="button" variant="outline" size="sm" className="w-fit" onClick={() => void booking.refetch()}>
            {t("common:actions.retry")}
          </Button>
        </Alert>
      ) : null}
      {canViewItem ? (
        <Link
          className={buttonVariants({ variant: "ghost", size: "sm" })}
          to="/booking/bookable-items/$globalId/{-$tab}"
          params={{ globalId: target.globalId, tab: undefined }}
        >
          <ArrowLeftIcon aria-hidden="true" />
          {t("bookings.details.returnToItemCalendar")}
        </Link>
      ) : (
        returnToMyBookings
      )}

      <section className="flex flex-wrap items-center gap-4">
        {target ? (
          <InventoryItem
            name={eventName}
            nameAs="h1"
            nameClassName="text-2xl font-semibold"
            globalId={target.globalId}
            idPlacement="title"
            className="min-w-full flex-1 p-0 sm:min-w-0"
            idLink={
              canViewItem ? (
                <Link
                  to="/booking/bookable-items/$globalId/{-$tab}"
                  params={{ globalId: target.globalId, tab: undefined }}
                  aria-label={t("bookings.details.viewItem", { globalId: target.globalId })}
                />
              ) : undefined
            }
          >
            {canViewItem && document.location ? (
              <InventoryLocationLink
                name={document.location.value.name}
                globalId={document.location.value.globalId}
                compact
              />
            ) : null}
          </InventoryItem>
        ) : (
          <div className="min-w-full flex-1 sm:min-w-0">
            <UnknownItem size="sm" className="p-0" />
            <p className="mt-1 text-sm text-muted-foreground">{t("bookings.details.unknownItemDescription")}</p>
          </div>
        )}
        <div
          data-slot="booking-event-header-actions"
          className="flex w-full min-w-0 flex-wrap items-center gap-3 sm:w-auto sm:shrink-0 [&_[data-slot=badge]]:h-[30px] [&_button]:h-[30px] [&_button]:min-h-[30px]"
        >
          <Badge ref={stateBadgeRef} tabIndex={-1} variant={document.state === "CANCELLED" ? "destructive" : "default"}>
            {document.state === "CANCELLED" ? t("bookings.details.cancelled") : t("bookings.details.confirmed")}
          </Badge>
          {canViewItem && document.state === "CONFIRMED" ? (
            <BookingCalendarFileButton bookingId={document.id} itemName={eventName} period={period} />
          ) : null}
          {!editing && document.canCancel && document.state === "CONFIRMED" ? (
            <DeleteBookingDialog
              bookingId={document.id}
              bookingVersion={document.version}
              itemName={eventName}
              period={formatBookingPeriod(
                document.start,
                document.end,
                preferences.timeZone,
                undefined,
                preferences.timeFormat,
              )}
              eventKind={document.kind}
              finalFocus={stateBadgeRef}
              onDeleted={() => {
                localNotices.dismiss(`booking-${bookingId}`);
                announce(
                  document.kind === "MAINTENANCE"
                    ? t("bookings.details.maintenanceCancelled")
                    : t("bookings.details.bookingCancelled"),
                );
              }}
            />
          ) : null}
        </div>
      </section>

      {editing && bookingItem.data ? (
        <div className="@4xl:hidden">
          <BookingItemInformationCard
            as="section"
            item={bookingItem.data}
            displayTimezone={preferences.timeZone}
            date={currentWallClock(document.start, preferences.timeZone).date}
          />
        </div>
      ) : null}

      <BookingEventContext.Provider
        value={{
          booking: document,
          displayTimeZone: preferences.timeZone,
          formId,
          editButtonRef,
          announce,
          reportBookingUpdated,
          refreshBooking,
        }}
      >
        <div className={editing ? "grid gap-6 @4xl:grid-cols-[minmax(0,13fr)_minmax(0,7fr)]" : detailColumnsClassName}>
          {editing && bookingItem.data ? (
            <div className="hidden min-w-0 @4xl:col-start-2 @4xl:row-start-1 @4xl:block">
              <BookingItemInformationCard
                item={bookingItem.data}
                displayTimezone={preferences.timeZone}
                date={currentWallClock(document.start, preferences.timeZone).date}
              />
            </div>
          ) : null}
          <Outlet />
          {!editing || !bookingItem.data ? (
            <BookingMetadataAside booking={document} displayTimeZone={preferences.timeZone} />
          ) : null}
        </div>
      </BookingEventContext.Provider>

      <p role="status" className="sr-only">
        {announcement}
      </p>
    </main>
  );
}
