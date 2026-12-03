import { Temporal } from "@js-temporal/polyfill";
import { type QueryClient, useMutation, useQueryClient } from "@tanstack/react-query";
import { Navigate, useNavigate } from "@tanstack/react-router";
import { SaveIcon, XIcon } from "lucide-react";
import { useCallback, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { useBookableItemConfiguration } from "@/modules/booking/creation/BookableItemPicker";
import { BookingForm, type BookingFormState, type BookingFormSubmission } from "@/modules/booking/creation/BookingForm";
import { isBookingOutcomeUncertain } from "@/modules/booking/creation/useCreateBooking";
import {
  type BookingDetails,
  ensureBookingDetails,
  isBookingOverlapError,
  updateBooking,
} from "@/modules/booking/domain/booking";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import { invalidateListBookingConfigurations } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import {
  getGetBookingQueryKey,
  getUpdateBookingMutationOptions,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import type { BookingsUpdate } from "@/modules/common/api/v2/generated/models/bookingsUpdate";
import { Button } from "@/modules/common/ui/button";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Panel, useBookingEvent } from "./BookingEventContext";

function editable(booking: BookingDetails): booking is BookingDetails & { canEdit: true; state: "CONFIRMED" } {
  return booking.canEdit && booking.state === "CONFIRMED";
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
  const { t } = useTranslation(["booking", "common"]);
  const { booking, displayTimeZone, formId, editButtonRef, announce, setDirty, refreshBooking } = useBookingEvent();
  const [base] = useState(booking);
  const [conflict, setConflict] = useState(false);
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
  const mutation = useMutation({
    mutationFn: async (submission: BookingFormSubmission) => {
      const start = Temporal.Instant.from(submission.window.start);
      const end = Temporal.Instant.from(submission.window.end);
      const patch: BookingsUpdate = {
        ...(start.equals(base.start) ? {} : { start }),
        ...(end.equals(base.end) ? {} : { end }),
        ...(submission.purpose !== base.purpose ? { purpose: submission.purpose } : {}),
      };
      if (Object.keys(patch).length === 0) return null;
      return updateBooking(base.id, base.version, patch);
    },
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
      if (error instanceof ApiV2ProblemError && error.code === "errors.booking.timeSlotBooking.target.unavailable") {
        await invalidateListBookingConfigurations(queryClient);
      }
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

  // Leaving the edit route clears the page's unsaved-changes guard.
  useEffect(() => () => setDirty(false), [setDirty]);

  const resetMutation = mutation.reset;
  const handleStateChange = useCallback(
    (state: BookingFormState) => {
      setDirty(state.dirty);
      if (mutation.isError && !conflict) {
        resetMutation();
      }
    },
    [setDirty, resetMutation, mutation.isError, conflict],
  );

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

  const blocked = conflict || isBookingOverlapError(mutation.error);

  return (
    <div ref={panelRef}>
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
            error={mutation.error && !conflict ? t(errorKey(mutation.error)) : undefined}
            submissionBlocked={blocked}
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
  );
}
