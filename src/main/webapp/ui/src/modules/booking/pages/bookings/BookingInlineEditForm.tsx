import { type QueryClient, useMutation, useQueryClient } from "@tanstack/react-query";
import { Navigate, useNavigate } from "@tanstack/react-router";
import { SaveIcon, XIcon } from "lucide-react";
import { useCallback, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { useBookableItemConfiguration } from "@/modules/booking/creation/BookableItemPicker";
import { BookingDayTimelineAside } from "@/modules/booking/creation/BookingDayTimelineAside";
import { BookingForm, type BookingFormState, type BookingFormSubmission } from "@/modules/booking/creation/BookingForm";
import { useBookingDraftAvailability } from "@/modules/booking/creation/useBookingDraftAvailability";
import { useBookingTimelineDraft } from "@/modules/booking/creation/useBookingTimelineDraft";
import { isBookingOutcomeUncertain } from "@/modules/booking/creation/useCreateBooking";
import {
  type BookingDetails,
  bookingEditMutationOptions,
  ensureBookingDetails,
  isBookingOverlapError,
} from "@/modules/booking/domain/booking";
import { wallClockDraftFromInstants } from "@/modules/booking/domain/bookingTime";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  getGetBookingQueryKey,
  getUpdateBookingMutationOptions,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import { useDirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { Button } from "@/modules/common/ui/button";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Panel, useBookingEvent } from "./BookingEventContext";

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

function errorKey(
  error: unknown,
):
  | "bookings.errors.generic"
  | "bookings.errors.window"
  | "bookings.errors.outcomeUncertain"
  | "bookings.errors.startInPast"
  | "bookings.errors.duration"
  | "bookings.errors.maximumDuration"
  | "bookings.errors.overlap"
  | "bookings.errors.granularity"
  | "bookings.errors.openingHours"
  | "bookings.errors.targetUnavailable"
  | "bookings.errors.forbidden"
  | "bookings.errors.noLongerEditable" {
  if (isBookingOutcomeUncertain(error)) return "bookings.errors.outcomeUncertain";
  if (!(error instanceof ApiV2ProblemError)) return "bookings.errors.generic";
  if (error.code === "errors.booking.timeSlotBooking.window") return "bookings.errors.window";
  if (error.code === "errors.booking.timeSlotBooking.startInPast") return "bookings.errors.startInPast";
  if (error.code === "errors.booking.timeSlotBooking.duration") return "bookings.errors.duration";
  if (error.code === "errors.booking.timeSlotBooking.maximumDuration") return "bookings.errors.maximumDuration";
  if (error.code === "errors.booking.timeSlotBooking.overlap") return "bookings.errors.overlap";
  if (error.code === "errors.booking.timeSlotBooking.granularity") return "bookings.errors.granularity";
  if (error.code === "errors.booking.timeSlotBooking.openingHours") return "bookings.errors.openingHours";
  if (error.code === "errors.booking.timeSlotBooking.target.unavailable") return "bookings.errors.targetUnavailable";
  if (error.code === "errors.api.v2.forbidden") return "bookings.errors.forbidden";
  if (error.code === "errors.booking.timeSlotBooking.state.transition") return "bookings.errors.noLongerEditable";
  return "bookings.errors.generic";
}

export default function BookingInlineEditForm() {
  const [draftVersion, setDraftVersion] = useState(0);
  return <BookingInlineEditSession key={draftVersion} onDiscard={() => setDraftVersion((version) => version + 1)} />;
}

function BookingInlineEditSession({ onDiscard }: { onDiscard: () => void }) {
  const { t } = useTranslation(["booking", "common"]);
  const { booking, displayTimeZone, formId, editButtonRef, announce, refreshBooking } = useBookingEvent();
  const [base] = useState(booking);
  const [saved, setSaved] = useState(false);
  const [conflict, setConflict] = useState(false);
  const draftBridge = useBookingTimelineDraft();
  const navigate = useNavigate({ from: "/booking/calendar/bookings/$id/edit/" });
  const queryClient = useQueryClient();
  const saveButtonRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  const configuration = useBookableItemConfiguration(editable(base) ? base.target.globalId : undefined);
  const toView = useCallback(() => {
    void navigate({
      to: "/booking/calendar/bookings/$id",
      params: { id: String(base.id) },
      replace: true,
      resetScroll: false,
    }).then(() => requestAnimationFrame(() => editButtonRef.current?.focus()));
  }, [base.id, editButtonRef, navigate]);
  const updateOptions = getUpdateBookingMutationOptions(queryClient);
  const editOptions = bookingEditMutationOptions(queryClient, base);
  const mutation = useMutation({
    mutationFn: (submission: BookingFormSubmission) => editOptions.mutationFn(submission),
    onSuccess: async (updated, _submission, onMutateResult, mutationContext) => {
      setSaved(true);
      if (!release()) toView();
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
      announce(t("bookings.details.edit.saved"));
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
          (error.code === "errors.api.v2.forbidden" ||
            error.code === "errors.booking.timeSlotBooking.state.transition"))
      ) {
        await refreshBooking();
      }
      await editOptions.onError(error);
      // The mutation renders its error and re-enables Save only after this callback settles.
      requestAnimationFrame(() => {
        if (!isBookingOverlapError(error)) {
          saveButtonRef.current?.focus();
          return;
        }
        const alert = panelRef.current?.querySelector<HTMLElement>("[role='alert']");
        alert?.setAttribute("tabindex", "-1");
        alert?.focus();
      });
    },
  });

  const dirty = Boolean(draftBridge.formState?.dirty || draftBridge.adjustmentPending || draftBridge.interactionActive);

  const { release } = useDirtyNavigationGuard({
    dirty: !saved && editable(booking) && dirty,
    pending: mutation.isPending && !saved,
  });
  const resetMutation = mutation.reset;
  const handleStateChange = useCallback(
    (state: BookingFormState) => {
      draftBridge.onStateChange(state);
      if (mutation.isError && !conflict) resetMutation();
    },
    [draftBridge.onStateChange, resetMutation, mutation.isError, conflict],
  );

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
      <Navigate to="/booking/calendar/bookings/$id" params={{ id: String(base.id) }} replace resetScroll={false} />
    );
  }
  if (!editable(base)) return null;

  const blocked =
    saved ||
    conflict ||
    isBookingOverlapError(mutation.error) ||
    draftBridge.adjustmentPending ||
    draftBridge.interactionActive ||
    availability.checking ||
    availability.blocksSubmission;

  return (
    <>
      <div ref={panelRef} className="@4xl:col-start-1 @4xl:row-span-2 @4xl:row-start-1">
        <Panel
          heading={t(
            base.kind === "MAINTENANCE" ? "bookings.details.edit.maintenanceTitle" : "bookings.details.edit.title",
          )}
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
                  onDiscard();
                  if (!release()) toView();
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
              pending={mutation.isPending || conflict || saved}
              error={
                mutation.error && !conflict
                  ? t(errorKey(mutation.error))
                  : !draftBridge.interactionActive && availability.violation && availability.conflicts.length === 0
                    ? t("bookings.errors.overlap")
                    : undefined
              }
              warning={
                !draftBridge.interactionActive && availability.failed
                  ? t("bookings.warnings.availabilityUnknown")
                  : undefined
              }
              conflicts={draftBridge.interactionActive ? [] : availability.conflicts}
              conflictSeverity={availability.conflictSeverity}
              submissionBlocked={blocked}
              windowAdjustment={draftBridge.windowAdjustment}
              windowAdjustmentTarget={draftBridge.windowAdjustmentTarget}
              onWindowAdjustmentApplied={draftBridge.onWindowAdjustmentApplied}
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
        <div className="@4xl:col-start-2 @4xl:row-start-2">
          <BookingDayTimelineAside
            target={configuration.data}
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
