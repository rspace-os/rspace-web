import { type QueryClient, useMutation, useQueryClient } from "@tanstack/react-query";
import { Navigate, useNavigate } from "@tanstack/react-router";
import { SaveIcon, XIcon } from "lucide-react";
import { useCallback, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { useBookableItemConfiguration } from "@/modules/booking/creation/BookableItemPicker";
import { BookingDayTimelineAside } from "@/modules/booking/creation/BookingDayTimelineAside";
import { BookingForm, type BookingFormState, type BookingFormSubmission } from "@/modules/booking/creation/BookingForm";
import { useBookingDraftAvailability } from "@/modules/booking/creation/useBookingDraftAvailability";
import { useBookingTimelineDraft } from "@/modules/booking/creation/useBookingTimelineDraft";
import {
  bookingProblemFeedback,
  isBookingConflictError,
  isBookingOutcomeUncertain,
} from "@/modules/booking/creation/useCreateBooking";
import {
  type BookingDetails,
  bookingEditMutationOptions,
  ensureBookingDetails,
} from "@/modules/booking/domain/booking";
import { wallClockDraftFromInstants } from "@/modules/booking/domain/bookingTime";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  getGetBookingQueryKey,
  getUpdateBookingMutationOptions,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import { Button } from "@/modules/common/ui/button";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Panel, useBookingEvent } from "./BookingEventContext";
import { bookingFormFeedback } from "./bookingFormFeedback";

function editable(booking: BookingDetails): booking is BookingDetails & {
  canEdit: true;
  state: "CONFIRMED";
  target: NonNullable<BookingDetails["target"]>;
  timezone: string;
} {
  return booking.canEdit && booking.state === "CONFIRMED" && booking.target !== null && booking.timezone !== null;
}

/** Whether the edit route may open: false only when the booking reads as not editable. */
export async function canOpenBookingEdit(queryClient: QueryClient, id: string): Promise<boolean> {
  const bookingId = Number(id);
  if (!Number.isSafeInteger(bookingId)) return true;
  // A failed read opens the route, so the page shows its own error state.
  const booking = await ensureBookingDetails(queryClient, bookingId).catch(() => null);
  return booking === null || editable(booking);
}

function focusOnMount(element: HTMLElement | null) {
  element?.focus();
}

export default function BookingInlineEditForm() {
  const { t } = useTranslation(["booking", "common"]);
  const { t: bookingT } = useTranslation("booking");
  const { booking, displayTimeZone, formId, editButtonRef, reportBookingUpdated, setDirty, refreshBooking } =
    useBookingEvent();
  const [base] = useState(booking);
  const [conflict, setConflict] = useState(false);
  const draftBridge = useBookingTimelineDraft();
  const navigate = useNavigate({ from: "/booking/calendar/bookings/$id/edit/" });
  const queryClient = useQueryClient();
  const saveButtonRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  const configuration = useBookableItemConfiguration(editable(base) ? base.target.globalId : undefined);
  const toView = async () => {
    await navigate({
      to: "/booking/calendar/bookings/$id",
      params: { id: String(base.id) },
      replace: true,
      resetScroll: false,
      ignoreBlocker: true,
    });
    requestAnimationFrame(() => editButtonRef.current?.focus());
  };
  const updateOptions = getUpdateBookingMutationOptions(queryClient);
  const editOptions = bookingEditMutationOptions(queryClient, base);
  const mutation = useMutation({
    mutationFn: (submission: BookingFormSubmission) => editOptions.mutationFn(submission),
    onSuccess: async (updated, _submission, onMutateResult, mutationContext) => {
      setDirty(false);
      await toView();
      if (updated) {
        updateOptions.onSuccess?.(
          { id: updated.id },
          { id: base.id, data: {}, headers: { "If-Match": `"${base.version}"` } },
          onMutateResult,
          mutationContext,
        );
        // The notice needs refreshed permissions: join the detail refetch started by generated
        // invalidation instead of restarting it.
        await queryClient.refetchQueries(
          { queryKey: getGetBookingQueryKey(base.id), type: "active" },
          { cancelRefetch: false },
        );
      }
      if (updated) reportBookingUpdated(updated, base.target?.value.name ?? t("common:values.unknownItem"));
    },
    onError: async (error) => {
      if (error instanceof ApiV2ProblemError && error.status === 412) {
        // The conflict alert focuses itself when it mounts.
        setConflict(true);
        return;
      }
      if (
        isBookingOutcomeUncertain(error) ||
        (error instanceof ApiV2ProblemError &&
          (error.code === "errors.api.v2.forbidden" || error.code === "errors.api.v2.booking.state.transition"))
      ) {
        await refreshBooking();
      }
      await editOptions.onError(error);
      // The mutation renders its error and re-enables Save only after this callback settles.
      requestAnimationFrame(() => {
        if (!isBookingConflictError(error)) {
          saveButtonRef.current?.focus();
          return;
        }
        const alert = panelRef.current?.querySelector<HTMLElement>("[role='alert']");
        alert?.setAttribute("tabindex", "-1");
        alert?.focus();
      });
    },
  });

  // Leaving the edit route clears the page's unsaved-changes guard.
  useEffect(() => () => setDirty(false), [setDirty]);
  // The page's unsaved-changes guard also covers a timeline adjustment the form has not taken yet.
  useEffect(() => {
    setDirty(Boolean(draftBridge.formState?.dirty || draftBridge.adjustmentPending || draftBridge.interactionActive));
  }, [draftBridge.adjustmentPending, draftBridge.formState?.dirty, draftBridge.interactionActive, setDirty]);

  const resetMutation = mutation.reset;
  const handleStateChange = (state: BookingFormState) => {
    draftBridge.onStateChange(state);
    setDirty(state.dirty);
    if (mutation.isError && !conflict) {
      resetMutation();
    }
  };

  const originalDraft = wallClockDraftFromInstants(base.start, base.end, displayTimeZone);
  const availability = useBookingDraftAvailability({
    formState: draftBridge.formState,
    displayTimezone: displayTimeZone,
    eventKind: base.kind,
    originalWindow: { start: base.start, end: base.end },
    excludedBookingId: base.id,
  });
  // The route opens only for an editable booking; one that stops being editable returns to the readout.
  if (!editable(booking)) {
    return (
      <Navigate
        to="/booking/calendar/bookings/$id"
        params={{ id: String(base.id) }}
        replace
        resetScroll={false}
        ignoreBlocker
      />
    );
  }
  if (!editable(base)) return null;

  const saveError = conflict ? undefined : mutation.error;
  const problem = bookingProblemFeedback(saveError, bookingT, {
    displayTimezone: displayTimeZone,
    target: configuration.data ?? undefined,
  });
  const feedback = bookingFormFeedback({
    problem,
    availability,
    interactionActive: draftBridge.interactionActive,
    fallbackError:
      !saveError && !draftBridge.interactionActive && availability.violation && availability.conflicts.length === 0
        ? bookingT("bookings.errors.overlap")
        : undefined,
    t: bookingT,
  });
  const blocked =
    conflict ||
    isBookingConflictError(mutation.error) ||
    draftBridge.adjustmentPending ||
    draftBridge.interactionActive ||
    availability.checking ||
    availability.blocksSubmission;

  return (
    <>
      <div ref={panelRef} className="min-w-0 @4xl:col-start-1 @4xl:row-span-2 @4xl:row-start-1">
        <Panel
          heading={
            base.kind === "MAINTENANCE" ? t("bookings.details.edit.maintenanceTitle") : t("bookings.details.edit.title")
          }
          headingId="booking-details-heading"
          headingRef={focusOnMount}
          action={
            <span className="flex gap-3">
              <Button
                ref={saveButtonRef}
                type="submit"
                size="xs"
                form={formId}
                disabled={mutation.isPending || blocked || !configuration.isSuccess || !configuration.data}
                aria-busy={mutation.isPending}
              >
                <SaveIcon aria-hidden="true" />
                {t("bookings.form.save")}
              </Button>
              <Button
                type="button"
                size="xs"
                variant="ghost"
                disabled={mutation.isPending}
                onClick={() => {
                  mutation.reset();
                  setDirty(false);
                  void toView();
                }}
              >
                <XIcon aria-hidden="true" />
                {t("bookings.details.edit.discard")}
              </Button>
            </span>
          }
        >
          {configuration.isPending ? (
            <div aria-busy="true" className="space-y-4">
              <p role="status" className="sr-only">
                {t("bookings.loadingConfiguration")}
              </p>
              <div aria-hidden="true" className="space-y-4">
                {[0, 1, 2].map((row) => (
                  <Skeleton key={row} className="h-12 w-full" />
                ))}
                <Skeleton className="h-24 w-full" />
              </div>
            </div>
          ) : null}
          {configuration.isError || (!configuration.isPending && !configuration.data) ? (
            <div className="space-y-3">
              <p role="alert" className="text-destructive">
                {t("bookings.errors.targetUnavailable")}
              </p>
              <Button type="button" variant="outline" onClick={() => void configuration.refetch()}>
                {t("common:actions.retry")}
              </Button>
            </div>
          ) : null}
          {configuration.data ? (
            <BookingForm
              mode="edit"
              layout="inline"
              formId={formId}
              displayTimezone={displayTimeZone}
              booking={base}
              configuration={configuration.data}
              pending={mutation.isPending || conflict}
              {...feedback}
              error={isBookingOutcomeUncertain(saveError) ? t("bookings.errors.outcomeUncertain") : feedback.error}
              submissionBlocked={blocked}
              windowAdjustment={draftBridge.windowAdjustment}
              windowAdjustmentTarget={draftBridge.windowAdjustmentTarget}
              onDraftChange={draftBridge.onDraftChange}
              onStateChange={handleStateChange}
              onSubmit={(submission) => mutation.mutateAsync(submission)}
            />
          ) : null}
          {conflict ? (
            <p ref={focusOnMount} role="alert" tabIndex={-1} className="mt-4 text-sm text-destructive">
              {t("bookings.details.edit.conflict")}
            </p>
          ) : null}
        </Panel>
      </div>
      {configuration.data ? (
        <div className="min-w-0 @4xl:col-start-2 @4xl:row-start-2">
          <BookingDayTimelineAside
            target={configuration.data}
            eventKind={base.kind === "MAINTENANCE" ? "MAINTENANCE" : "BOOKING"}
            formContainerRef={panelRef}
            draft={draftBridge.draft ?? originalDraft}
            timezone={displayTimeZone}
            disabledReason={
              mutation.isPending
                ? t("dayTimeline.vertical.saving")
                : conflict
                  ? t("bookings.details.edit.conflict")
                  : undefined
            }
            onInteractionChange={draftBridge.onInteractionChange}
            onChange={(draft) => draftBridge.onTimelineChange(draft, configuration.data?.globalId)}
          />
        </div>
      ) : null}
    </>
  );
}
