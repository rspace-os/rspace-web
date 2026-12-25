import { Temporal } from "@js-temporal/polyfill";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { type ShouldBlockFn, useLocation } from "@tanstack/react-router";
import { isEqual } from "es-toolkit";
import { TriangleAlertIcon } from "lucide-react";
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
import { isEditableBooking } from "@/modules/booking/creation/editableBooking";
import { TimelineWindowEditor } from "@/modules/booking/creation/TimelineWindowEditor";
import { timelinePolicy } from "@/modules/booking/creation/timelineRange";
import { useBookingDraftAvailability } from "@/modules/booking/creation/useBookingDraftAvailability";
import {
  bookingProblemFeedback,
  isBookingConflictError,
  isBookingOutcomeUncertain,
} from "@/modules/booking/creation/useCreateBooking";
import { type BookingListDocument, bookingEditMutationOptions, fetchBooking } from "@/modules/booking/domain/booking";
import { useBookingTimeFormat } from "@/modules/booking/domain/bookingDisplayPreferences";
import { invalidateBookingRecord } from "@/modules/booking/domain/bookingInvalidation";
import {
  bookingDisplayLocale,
  formatBookingDateTime,
  wallClockDraftFromInstants,
} from "@/modules/booking/domain/bookingTime";
import { createBookingEventNotice, useBookingNotices } from "@/modules/booking/feedback/BookingNotices";
import { bookingFormFeedback } from "@/modules/booking/pages/bookings/bookingFormFeedback";
import { isApiV2Problem } from "@/modules/common/api/v2/ApiV2ProblemError";
import { getSearchCalendarEventsQueryKey } from "@/modules/common/api/v2/generated/booking-calendar/booking-calendar";
import { getSearchCalendarCatalogueQueryKey } from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import { getUpdateBookingMutationOptions } from "@/modules/common/api/v2/generated/bookings/bookings";
import { useDirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { Alert, AlertDescription } from "@/modules/common/ui/alert";
import { Button } from "@/modules/common/ui/button";
import { Skeleton } from "@/modules/common/ui/skeleton";

const leavesCalendarEditor = ({ current, next }: Parameters<ShouldBlockFn>[0]) =>
  current.pathname !== next.pathname || !isEqual(current.search, next.search);

/** A save rejected because the booking changed after the version the draft was saved against. */
function isStaleEditError(error: unknown): boolean {
  return (
    isApiV2Problem(error, { status: 412 }) ||
    isApiV2Problem(error, { code: "errors.booking.timeSlotBooking.concurrentModification" })
  );
}

export const BookingEditorsContext = React.createContext<
  | {
      setEditors: React.Dispatch<React.SetStateAction<Map<string, BookingListDocument>>>;
      positions: ReadonlyMap<number, BookingListDocument>;
    }
  | undefined
>(undefined);

export function InlineBookingEditor({
  event,
  timezone,
  timelineDate,

  onClose,
  timelineEventElement,
}: {
  event: BookingListDocument & EditableBooking;
  timezone: string;
  timelineDate?: string;
  onClose: () => void;
  timelineEventElement?: HTMLElement | null;
}) {
  const { t } = useTranslation(["booking", "common"]);
  const { t: bookingT } = useTranslation("booking");
  const queryClient = useQueryClient();
  const searchStr = useLocation({ select: (location) => location.searchStr });
  const notices = useBookingNotices();
  const timeFormat = useBookingTimeFormat();
  const displayLocale = bookingDisplayLocale(timeFormat);
  const configuration = useBookableItemConfiguration(event.target.globalId);
  // The booking the draft started from: the form's defaults and the base of the patch. A refetched `event` (a newer
  // version) never replaces the draft; only discarding it does.
  const [base, setBase] = React.useState(event);
  const editorId = React.useId();
  const setEditors = React.useContext(BookingEditorsContext)?.setEditors;
  React.useEffect(() => {
    setEditors?.((current) => new Map(current).set(editorId, base));
    return () =>
      setEditors?.((current) => {
        const next = new Map(current);
        next.delete(editorId);
        return next;
      });
  }, [editorId, base, setEditors]);
  const [formKey, setFormKey] = React.useState(0);
  // The version a save was rejected against because the booking had changed; set until the draft is saved or discarded.
  const [rejectedVersion, setRejectedVersion] = React.useState<number>();
  const staleEdit = rejectedVersion !== undefined;
  const [latest, setLatest] = React.useState<BookingListDocument & EditableBooking>();
  const [confirmedVersion, setConfirmedVersion] = React.useState<number>();
  const [checkingOutcome, setCheckingOutcome] = React.useState(false);
  const editorRef = React.useRef<HTMLDivElement>(null);
  const staleAlertRef = React.useRef<HTMLDivElement>(null);
  const [formState, setFormState] = React.useState<BookingFormState | null>(null);
  const [windowAdjustment, setWindowAdjustment] = React.useState<BookingFormState["draft"]>();
  const updateOptions = getUpdateBookingMutationOptions(queryClient);
  const refreshBooking = () =>
    Promise.all([
      invalidateBookingRecord(queryClient, event.id),
      queryClient.invalidateQueries({ queryKey: getSearchCalendarEventsQueryKey() }),
      queryClient.invalidateQueries({ queryKey: getSearchCalendarCatalogueQueryKey() }),
    ]);
  const editOptions = bookingEditMutationOptions(queryClient, base, staleEdit);
  const mutation = useMutation({
    mutationFn: ({ submission, version }: { submission: BookingFormSubmission; version: number }) =>
      editOptions.mutationFn(submission, version),
    onSuccess: async (updated, { submission }, onMutateResult, mutationContext) => {
      flushSync(onClose);
      if (updated) {
        await updateOptions.onSuccess?.(
          { id: updated.id },
          { id: event.id, data: {}, headers: { "If-Match": `"${event.version}"` } },
          onMutateResult,
          mutationContext,
        );
      }
      if (updated) {
        notices.notify(
          "calendar",
          createBookingEventNotice({
            event: updated,
            message:
              updated.kind === "MAINTENANCE"
                ? t("bookings.feedback.maintenanceUpdated", { itemName: submission.target.name })
                : t("bookings.feedback.eventUpdated", { itemName: submission.target.name }),
            timeZone: timezone,
            searchStr,
          }),
        );
      }
    },
    onError: async (error, { version, submission }) => {
      if (isStaleEditError(error) || isBookingOutcomeUncertain(error)) {
        setConfirmedVersion(undefined);
        setLatest(undefined);
        setCheckingOutcome(true);
        try {
          const server = await fetchBooking(event.id);
          if (
            isBookingOutcomeUncertain(error) &&
            Temporal.Instant.compare(server.start, submission.window.start) === 0 &&
            Temporal.Instant.compare(server.end, submission.window.end) === 0 &&
            server.purpose === submission.purpose &&
            server.state === base.state
          ) {
            onClose();
          } else {
            setRejectedVersion(version);
            if (isEditableBooking(server)) {
              setLatest({ ...event, ...server });
            }
          }
          await refreshBooking();
        } catch {
          // Keep the original precondition until the server can be checked.
          setRejectedVersion(version);
        } finally {
          setCheckingOutcome(false);
        }
        return;
      }
      if (
        isApiV2Problem(error, { code: ["errors.api.v2.forbidden", "errors.booking.timeSlotBooking.state.transition"] })
      ) {
        await refreshBooking();
      }
      await editOptions.onError(error);
    },
  });
  useDirtyNavigationGuard({
    dirty: Boolean(formState?.dirty || windowAdjustment),
    pending: mutation.isPending,
    shouldBlockNavigation: leavesCalendarEditor,
  });
  const resetMutation = mutation.reset;
  const clearMutationErrorOnChange = (state: BookingFormState) => {
    setFormState(state);
    setWindowAdjustment(undefined);
    if (!mutation.isError) return;
    resetMutation();
  };
  React.useEffect(() => {
    if (rejectedVersion !== undefined) staleAlertRef.current?.focus();
  }, [rejectedVersion]);
  const discardDraft = () => {
    if (!latest) {
      onClose();
      return;
    }
    // Commit the reloaded form now: the focused discard button leaves with the alert, and focus must move to the
    // new purpose field before the popover reclaims it.
    flushSync(() => {
      resetMutation();
      setBase(latest ?? event);
      setRejectedVersion(undefined);
      setLatest(undefined);
      setConfirmedVersion(undefined);
      setFormState(null);
      setWindowAdjustment(undefined);
      setFormKey((key) => key + 1);
    });
    editorRef.current?.querySelector<HTMLElement>("textarea")?.focus();
  };
  const enteredWindow = formState?.enteredWindow;
  const availability = useBookingDraftAvailability({
    formState: formState ?? undefined,
    displayTimezone: timezone,
    eventKind: event.kind,
    originalWindow: { start: base.start, end: base.end },
    excludedBookingId: event.id,
  });
  // Keeps the policy's identity, so the timeline editor's adjuster is rebuilt only when the item or kind changes.
  const policy = React.useMemo(
    () =>
      configuration.data
        ? timelinePolicy(configuration.data, event.kind === "MAINTENANCE" ? "MAINTENANCE" : "BOOKING")
        : undefined,
    [configuration.data, event.kind],
  );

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
  const retryConfiguration = (
    <Button type="button" variant="outline" size="sm" onClick={() => void configuration.refetch()}>
      {t("common:actions.retry")}
    </Button>
  );
  if (!configuration.data) {
    return (
      <div className="space-y-3 border-border border-t p-4">
        <p role="alert">{t("bookings.errors.targetUnavailable")}</p>
        <div className="flex gap-2">
          {retryConfiguration}
          <Button type="button" variant="ghost" size="sm" onClick={onClose}>
            {t("bookings.form.cancel")}
          </Button>
        </div>
      </div>
    );
  }
  const timelineDraft =
    windowAdjustment ?? formState?.draft ?? wallClockDraftFromInstants(base.start, base.end, timezone);
  // The stale-edit alert below explains a 412 for as long as the draft is kept, so the form does not repeat it.
  const saveError = isStaleEditError(mutation.error) ? null : mutation.error;
  // A buffer rejection needs its own sentence; a server-named overlap is listed alongside the local conflicts.
  const problem = bookingProblemFeedback(saveError, bookingT, {
    displayTimezone: timezone,
    target: configuration.data,
  });
  const feedback = bookingFormFeedback({
    problem,
    availability,
    interactionActive: false,
    fallbackError:
      !saveError && availability.violation && availability.conflicts.length === 0
        ? bookingT("bookings.errors.overlap")
        : undefined,
    t: bookingT,
  });
  return (
    <>
      {timelineDate && timelineEventElement && policy ? (
        <TimelineWindowEditor
          anchor={timelineEventElement}
          verticalAnchor={timelineEventElement.closest<HTMLElement>("[data-event-id]") ?? timelineEventElement}
          date={timelineDate}
          timezone={timezone}
          draft={timelineDraft}
          policy={policy}
          onChange={setWindowAdjustment}
          tone={event.kind === "MAINTENANCE" ? "maintenance" : "booking"}
        />
      ) : null}
      <div
        ref={editorRef}
        className="flex min-h-0 max-h-[min(22rem,45vh)] max-sm:max-h-[60dvh] flex-col border-border border-t"
      >
        {staleEdit ? (
          <div className="shrink-0 space-y-2 border-border border-b px-4 py-3">
            <Alert
              ref={staleAlertRef}
              tabIndex={-1}
              variant="destructive"
              className="outline-none focus-visible:ring-3 focus-visible:ring-ring/40"
            >
              <TriangleAlertIcon aria-hidden="true" />
              <AlertDescription>{t("calendar.inlineEditor.staleEdit")}</AlertDescription>
            </Alert>
            {latest ? (
              <>
                <p>
                  {t("calendar.inlineEditor.serverInterval", {
                    start: formatBookingDateTime(latest.start, timezone, displayLocale, timeFormat),
                    end: formatBookingDateTime(latest.end, timezone, displayLocale, timeFormat),
                  })}
                </p>
                <p>
                  {t("calendar.inlineEditor.draftInterval", {
                    start: formatBookingDateTime(
                      enteredWindow?.start ?? base.start,
                      timezone,
                      displayLocale,
                      timeFormat,
                    ),
                    end: formatBookingDateTime(enteredWindow?.end ?? base.end, timezone, displayLocale, timeFormat),
                  })}
                </p>
                <Button
                  type="button"
                  size="xs"
                  disabled={mutation.isPending || checkingOutcome}
                  onClick={() => setConfirmedVersion(latest.version)}
                >
                  {t("calendar.inlineEditor.confirmInterval", {})}
                </Button>
              </>
            ) : null}
            {!latest ? (
              <Button
                type="button"
                size="xs"
                disabled={checkingOutcome || mutation.isPending}
                onClick={async () => {
                  setCheckingOutcome(true);
                  try {
                    const server = await fetchBooking(event.id);
                    if (isEditableBooking(server)) {
                      setLatest({ ...event, ...server });
                    }
                  } catch {
                    // Leave retry and discard available after an unsuccessful re-check.
                  } finally {
                    setCheckingOutcome(false);
                  }
                }}
              >
                {t("common:actions.retry")}
              </Button>
            ) : null}
            <Button
              type="button"
              variant="outline"
              size="xs"
              disabled={mutation.isPending || checkingOutcome}
              onClick={discardDraft}
            >
              {t("calendar.inlineEditor.discardStaleEdit")}
            </Button>
          </div>
        ) : null}
        {configuration.isError ? (
          <div className="flex shrink-0 flex-wrap items-center gap-2 border-border border-b px-4 py-3">
            <p role="alert">{t("bookings.errors.targetUnavailable")}</p>
            {retryConfiguration}
          </div>
        ) : null}
        <BookingForm
          key={formKey}
          mode="edit"
          density="compact"
          displayTimezone={timezone}
          booking={base}
          configuration={configuration.data}
          pending={mutation.isPending || checkingOutcome}
          {...feedback}
          error={isBookingOutcomeUncertain(saveError) ? t("bookings.errors.outcomeUncertain") : feedback.error}
          submissionBlocked={
            availability.checking ||
            availability.blocksSubmission ||
            isBookingConflictError(mutation.error) ||
            (staleEdit && (!latest || confirmedVersion !== latest.version)) ||
            checkingOutcome
          }
          windowAdjustment={windowAdjustment}
          onStateChange={clearMutationErrorOnChange}
          onCancel={() => {
            mutation.reset();
            onClose();
          }}
          onSubmit={(submission) =>
            mutation.mutateAsync({
              submission,
              version: staleEdit && latest && confirmedVersion === latest.version ? latest.version : base.version,
            })
          }
        />
      </div>
    </>
  );
}
