import { Temporal } from "@js-temporal/polyfill";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import type { ShouldBlockFn } from "@tanstack/react-router";
import { isEqual } from "es-toolkit";
import * as React from "react";
import { flushSync } from "react-dom";
import { useTranslation } from "react-i18next";
import { useBookableItemConfiguration } from "@/modules/booking/creation/BookableItemPicker";
import {
  BookingForm,
  type BookingFormState,
  type BookingFormSubmission,
  type EditableBooking,
} from "@/modules/booking/creation/BookingForm";
import { TimelineWindowEditor } from "@/modules/booking/creation/TimelineWindowEditor";
import { timelinePolicy } from "@/modules/booking/creation/timelineRange";
import {
  bookingProblemFeedback,
  isBookingConflictError,
  isBookingOutcomeUncertain,
  withBookingProblemConflict,
} from "@/modules/booking/creation/useCreateBooking";
import { bookingConflicts, calendarAvailabilityRow } from "@/modules/booking/domain/availability";
import { type BookingListDocument, bookingEditMutationOptions } from "@/modules/booking/domain/booking";
import { ALWAYS_OPEN } from "@/modules/booking/domain/bookingOpeningHours";
import { wallClockDraftFromInstants } from "@/modules/booking/domain/bookingTime";
import { useCalendarAvailability } from "@/modules/booking/domain/useCalendarAvailability";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import { getSearchCalendarEventsQueryKey } from "@/modules/common/api/v2/generated/booking-calendar/booking-calendar";
import { getSearchCalendarCatalogueQueryKey } from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import {
  getUpdateBookingMutationOptions,
  invalidateGetBooking,
  invalidateListBookings,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import { useDirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { Button } from "@/modules/common/ui/button";
import { Skeleton } from "@/modules/common/ui/skeleton";

const leavesCalendarEditor = ({ current, next }: Parameters<ShouldBlockFn>[0]) =>
  current.pathname !== next.pathname || !isEqual(current.search, next.search);

export const BookingEditorsContext = React.createContext<
  | {
      setEditors: React.Dispatch<React.SetStateAction<Map<string, BookingListDocument>>>;
      positions: ReadonlyMap<number, BookingListDocument>;
    }
  | undefined
>(undefined);

export function InlineBookingEditor({
  event: initialEvent,
  timezone,
  timelineDate,

  onClose,
}: {
  event: BookingListDocument & EditableBooking;
  timezone: string;
  timelineDate?: string;
  onClose: () => void;
}) {
  const { t } = useTranslation(["booking", "common"]);
  const { t: bookingT } = useTranslation("booking");
  const queryClient = useQueryClient();
  const [event, setEvent] = React.useState(initialEvent);
  const [formEvent, setFormEvent] = React.useState(initialEvent);
  const anchorEvent = React.useRef(initialEvent).current;
  const editorId = React.useId();
  const setEditors = React.useContext(BookingEditorsContext)?.setEditors;
  React.useEffect(() => {
    setEditors?.((current) => new Map(current).set(editorId, anchorEvent));
    return () =>
      setEditors?.((current) => {
        const next = new Map(current);
        next.delete(editorId);
        return next;
      });
  }, [editorId, anchorEvent, setEditors]);
  const configuration = useBookableItemConfiguration(event.target.globalId);
  const [formState, setFormState] = React.useState<BookingFormState | null>(null);
  const [windowAdjustment, setWindowAdjustment] = React.useState<BookingFormState["draft"]>();
  const updateOptions = getUpdateBookingMutationOptions(queryClient);
  const editOptions = bookingEditMutationOptions(queryClient, event);
  const mutation = useMutation({
    mutationFn: (submission: BookingFormSubmission) => editOptions.mutationFn(submission),
    onSuccess: async (updated, _variables, onMutateResult, mutationContext) => {
      flushSync(onClose);
      if (updated) {
        await updateOptions.onSuccess?.(
          { id: updated.id },
          { id: event.id, data: {}, headers: { "If-Match": `"${event.version}"` } },
          onMutateResult,
          mutationContext,
        );
      }
      await Promise.all([
        invalidateListBookings(queryClient, undefined, { cancelRefetch: false }),
        invalidateGetBooking(queryClient, event.id, undefined, { cancelRefetch: false }),
        queryClient.invalidateQueries({ queryKey: getSearchCalendarEventsQueryKey() }, { cancelRefetch: false }),
        queryClient.invalidateQueries({ queryKey: getSearchCalendarCatalogueQueryKey() }, { cancelRefetch: false }),
      ]);
    },
    onError: async (error) => {
      if (
        isBookingOutcomeUncertain(error) ||
        (error instanceof ApiV2ProblemError &&
          (error.status === 412 ||
            error.code === "errors.booking.timeSlotBooking.concurrentModification" ||
            error.code === "errors.api.v2.forbidden" ||
            error.code === "errors.booking.timeSlotBooking.state.transition"))
      ) {
        await Promise.all([
          invalidateListBookings(queryClient),
          invalidateGetBooking(queryClient, event.id),
          queryClient.invalidateQueries({ queryKey: getSearchCalendarEventsQueryKey() }),
          queryClient.invalidateQueries({ queryKey: getSearchCalendarCatalogueQueryKey() }),
        ]);
      }
      await editOptions.onError(error);
    },
  });
  useDirtyNavigationGuard({
    dirty: Boolean(formState?.dirty || windowAdjustment),
    pending: mutation.isPending,
    shouldBlockNavigation: leavesCalendarEditor,
  });
  if (event !== initialEvent && !mutation.isPending) {
    setEvent(initialEvent);
    if (!isBookingOutcomeUncertain(mutation.error)) setFormEvent(initialEvent);
  }
  const resetMutation = mutation.reset;
  const clearMutationErrorOnChange = React.useCallback(
    (state: BookingFormState) => {
      setFormState(state);
      setWindowAdjustment(undefined);
      if (!mutation.isError) return;
      resetMutation();
    },
    [mutation.isError, resetMutation],
  );
  // Checked as soon as both endpoints are entered, before the item's rules are met.
  const enteredWindow = formState?.enteredWindow;
  const intervalChanged = Boolean(
    enteredWindow &&
      (Temporal.Instant.compare(enteredWindow.start, event.start) !== 0 ||
        Temporal.Instant.compare(enteredWindow.end, event.end) !== 0),
  );
  const availabilityRow = configuration.data
    ? calendarAvailabilityRow({
        ...configuration.data,
        // Opening hours are the form's own check, so closed time must not read as an overlap here.
        ...ALWAYS_OPEN,
        // Fetch overlaps even when the configuration permits double booking so the form can explain them.
        allowDoubleBooking: false,
      })
    : undefined;
  const availabilityInterval = enteredWindow
    ? {
        ...enteredWindow,
        date: formState.draft.startDate,
        timeZone: configuration.data?.timezone ?? timezone,
        elapsedMinutes: (Date.parse(enteredWindow.end) - Date.parse(enteredWindow.start)) / 60_000,
      }
    : { start: "", end: "", date: "", timeZone: timezone, elapsedMinutes: 0 };
  const availability = useCalendarAvailability(
    availabilityRow && intervalChanged ? [availabilityRow] : [],
    availabilityInterval,
  );
  const checkingAvailability = Boolean(availabilityRow && intervalChanged && availability.isPending);
  // Keeps the policy's identity, so the timeline editor's adjuster is rebuilt only when the item or kind changes.
  const policy = React.useMemo(
    () =>
      configuration.data
        ? timelinePolicy(configuration.data, event.kind === "MAINTENANCE" ? "MAINTENANCE" : "BOOKING")
        : undefined,
    [configuration.data, event.kind],
  );
  const availabilityViolation = Boolean(
    availability.isSuccess &&
      availability.data.get(event.target.globalId)?.some((interval) => interval.source.id !== `booking:${event.id}`),
  );
  const conflicts = availabilityViolation
    ? bookingConflicts(availability.data?.get(event.target.globalId) ?? [], timezone, event.id)
    : [];
  const canOverlapBookings =
    event.kind === "BOOKING" &&
    configuration.data?.allowDoubleBooking === true &&
    conflicts.length > 0 &&
    conflicts.every(({ kind }) => kind === "BOOKING");
  const conflictBlocksSubmission = availabilityViolation && !canOverlapBookings;

  if (configuration.isPending) {
    return (
      <div className="space-y-4 border-border border-t p-4" aria-busy="true">
        <p role="status" className="sr-only">
          {t("bookings.loadingConfiguration")}
        </p>
        <Skeleton aria-hidden="true" className="h-12 w-full" />
        <Skeleton aria-hidden="true" className="h-24 w-full" />
      </div>
    );
  }
  if (configuration.isError || !configuration.data) {
    return (
      <div className="space-y-3 border-border border-t p-4">
        <p role="alert">{t("bookings.errors.targetUnavailable")}</p>
        <div className="flex gap-2">
          <Button type="button" variant="outline" size="sm" onClick={() => void configuration.refetch()}>
            {t("common:actions.retry")}
          </Button>
          <Button type="button" variant="ghost" size="sm" onClick={onClose}>
            {t("bookings.form.cancel")}
          </Button>
        </div>
      </div>
    );
  }
  const timelineEventElement = timelineDate
    ? Array.from(document.querySelectorAll<HTMLElement>(`[data-event-id="${event.id}"]`)).find(
        (element) => element.closest<HTMLElement>("[data-timeline-date]")?.dataset.timelineDate === timelineDate,
      )
    : undefined;
  const timelineDraft =
    windowAdjustment ?? formState?.draft ?? wallClockDraftFromInstants(event.start, event.end, timezone);
  // A buffer rejection needs its own sentence; a server-named overlap is listed alongside the local conflicts.
  const problem = bookingProblemFeedback(mutation.error, bookingT, {
    displayTimezone: timezone,
    target: configuration.data,
  });
  return (
    <>
      {timelineDate && timelineEventElement && policy ? (
        <TimelineWindowEditor
          anchor={timelineEventElement}
          verticalAnchor={timelineEventElement}
          date={timelineDate}
          timezone={timezone}
          draft={timelineDraft}
          policy={policy}
          onChange={setWindowAdjustment}
          tone={event.kind === "MAINTENANCE" ? "maintenance" : "booking"}
        />
      ) : null}
      <div className="flex min-h-0 max-h-[min(22rem,45vh)] max-sm:max-h-[60dvh] flex-col border-border border-t">
        <BookingForm
          key={formEvent.version}
          mode="edit"
          density="compact"
          displayTimezone={timezone}
          booking={formEvent}
          configuration={configuration.data}
          pending={mutation.isPending}
          error={
            isBookingOutcomeUncertain(mutation.error)
              ? t("bookings.errors.outcomeUncertain")
              : (problem.message ??
                (!mutation.error && availabilityViolation && conflicts.length === 0
                  ? t("bookings.errors.overlap")
                  : undefined))
          }
          conflicts={withBookingProblemConflict(conflicts, problem.conflict)}
          conflictSeverity={canOverlapBookings && !isBookingConflictError(mutation.error) ? "warning" : "error"}
          submissionBlocked={checkingAvailability || conflictBlocksSubmission || isBookingConflictError(mutation.error)}
          windowAdjustment={windowAdjustment}
          onStateChange={clearMutationErrorOnChange}
          onCancel={() => {
            mutation.reset();
            onClose();
          }}
          onSubmit={(submission) => mutation.mutateAsync(submission)}
        />
      </div>
    </>
  );
}
