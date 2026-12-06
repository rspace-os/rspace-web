import { useBlocker, useNavigate, useRouter } from "@tanstack/react-router";
import { XIcon } from "lucide-react";
import * as React from "react";
import { useTranslation } from "react-i18next";
import { BookingForm, type BookingFormState } from "@/modules/booking/creation/BookingForm";
import type { BookingCreationDraft } from "@/modules/booking/creation/bookingCreationDraft";
import { type BookingCreationContext, useBookingCreationStore } from "@/modules/booking/creation/bookingCreationStore";
import { DraftMarker } from "@/modules/booking/creation/DraftMarker";
import { timelinePolicy } from "@/modules/booking/creation/timelineRange";
import {
  bookingProblemFeedback,
  isBookingConflictError,
  isBookingOutcomeUncertain,
  useCreateBooking,
} from "@/modules/booking/creation/useCreateBooking";

import { bookingConflicts, calendarAvailabilityRow } from "@/modules/booking/domain/availability";
import { useBookingDisplayPreferences } from "@/modules/booking/domain/bookingDisplayPreferences";
import { useCalendarAvailability } from "@/modules/booking/domain/useCalendarAvailability";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/modules/common/ui/alert-dialog";
import { Button } from "@/modules/common/ui/button";
import { InventoryItem } from "@/modules/common/ui/inventory-item";
import { Popover, PopoverContent, PopoverDescription, PopoverHeader, PopoverTitle } from "@/modules/common/ui/popover";

export function ActiveBookingCreationDialog({ creation }: { creation: BookingCreationContext }) {
  const { t } = useTranslation("booking");
  const { t: commonT } = useTranslation("common");
  const navigate = useNavigate();
  const preferences = useBookingDisplayPreferences();
  const router = useRouter();
  const endCreation = useBookingCreationStore((state) => state.endCreation);
  const mutation = useCreateBooking();
  const [formState, setFormState] = React.useState<BookingFormState | null>(null);
  const [windowAdjustment, setWindowAdjustment] = React.useState<BookingFormState["draft"]>();
  const [confirmClose, setConfirmClose] = React.useState(false);
  const dirty = formState?.dirty ?? false;
  const closingRef = React.useRef(false);
  // Cleared when the dialog hands focus to the page it opens instead of returning it to its trigger.
  const returnFocusRef = React.useRef(true);
  const shouldBlock = React.useCallback(() => dirty && !closingRef.current, [dirty]);
  const blocker = useBlocker({
    shouldBlockFn: shouldBlock,
    withResolver: true,
    enableBeforeUnload: shouldBlock,
  });

  // Stable, so the navigation subscription below is not renewed on every render.
  const closeCreation = React.useCallback(() => {
    closingRef.current = true;
    endCreation(creation.ownerId);
  }, [creation.ownerId, endCreation]);

  // A navigation that leaves the page closes a clean dialog; a search-only change keeps it open.
  React.useEffect(
    () =>
      router.subscribe("onResolved", ({ pathChanged }) => {
        if (pathChanged && !dirty) closeCreation();
      }),
    [closeCreation, dirty, router],
  );

  // A blocked navigation whose form has since become clean goes ahead without asking.
  React.useEffect(() => {
    if (blocker.status !== "blocked") return;
    if (!dirty) {
      closeCreation();
      blocker.proceed();
    }
  }, [blocker, closeCreation, dirty]);

  const requestClose = () => {
    if (dirty) setConfirmClose(true);
    else closeCreation();
  };

  const openMoreOptions = () => {
    if (maintenance) return;
    const draft: BookingCreationDraft | undefined = formState
      ? {
          targetGlobalId: formState.target?.globalId,
          window: formState.draft,
          purpose: formState.purpose,
        }
      : undefined;
    const search = {
      date: formState?.draft.startDate ?? creation.initialDate,
      target: formState?.target?.globalId ?? creation.target?.globalId,
    };
    returnFocusRef.current = false;
    closeCreation();
    window.setTimeout(
      () =>
        void navigate({
          to: "/booking/calendar/bookings/add",
          search,
          ...(draft ? { state: (previous) => ({ ...previous, bookingCreationDraft: draft }) } : {}),
        }),
      0,
    );
  };

  const discard = () => {
    setConfirmClose(false);
    closeCreation();
    if (blocker.status === "blocked") blocker.proceed();
  };

  const keepEditing = () => {
    setConfirmClose(false);
    if (blocker.status === "blocked") blocker.reset();
  };

  const resetMutation = mutation.reset;
  const updateFormState = React.useCallback(
    (state: BookingFormState) => {
      setFormState(state);
      setWindowAdjustment(undefined);
      if (!mutation.isError || isBookingOutcomeUncertain(mutation.error)) return;
      resetMutation();
    },
    [mutation.error, mutation.isError, resetMutation],
  );

  const maintenance = creation.eventKind === "MAINTENANCE";
  const availabilityTarget = formState?.target ?? creation.target;
  const availabilityRow = availabilityTarget
    ? calendarAvailabilityRow({
        ...availabilityTarget,
        openingHours: maintenance
          ? [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" }))
          : availabilityTarget.openingHours,
        // Fetch overlaps even when double booking is allowed, so the form can explain them.
        allowDoubleBooking: false,
      })
    : undefined;
  const availabilityInterval = formState?.window
    ? {
        ...formState.window,
        date: formState.draft.startDate,
        timeZone: availabilityTarget?.timezone ?? preferences.timeZone,
        elapsedMinutes: (Date.parse(formState.window.end) - Date.parse(formState.window.start)) / 60_000,
      }
    : { start: "", end: "", date: "", timeZone: preferences.timeZone, elapsedMinutes: 0 };
  const availability = useCalendarAvailability(
    availabilityRow && formState?.window ? [availabilityRow] : [],
    availabilityInterval,
  );
  const checkingAvailability = Boolean(availabilityRow && formState?.window && availability.isPending);
  const availabilityViolation = Boolean(
    availability.isSuccess &&
      availabilityTarget &&
      (availability.data.get(availabilityTarget.globalId)?.length ?? 0) > 0,
  );
  const conflicts = availabilityViolation
    ? bookingConflicts(availability.data?.get(availabilityTarget?.globalId ?? "") ?? [], preferences.timeZone)
    : [];
  const canOverlapBookings =
    creation.eventKind === "BOOKING" &&
    availabilityTarget?.allowDoubleBooking === true &&
    conflicts.length > 0 &&
    conflicts.every(({ kind }) => kind === "BOOKING");
  const conflictBlocksSubmission = availabilityViolation && !canOverlapBookings;

  const problem = bookingProblemFeedback(mutation.error, t, {
    target: availabilityTarget && {
      maxBookingDurationMinutes: maintenance ? 0 : availabilityTarget.maxBookingDurationMinutes,
    },
    creation: true,
  });
  // Keeps the policy's identity, so the timeline editor's adjuster is rebuilt only when the item or kind changes.
  const policy = React.useMemo(
    () =>
      availabilityTarget ? timelinePolicy(availabilityTarget, maintenance ? "MAINTENANCE" : "BOOKING") : undefined,
    [availabilityTarget, maintenance],
  );
  const anchor = document.getElementById(creation.triggerId);
  const markerDraft = windowAdjustment ?? formState?.draft ?? creation.window;

  return (
    <>
      {markerDraft ? (
        <DraftMarker
          creation={creation}
          draft={markerDraft}
          timeZone={preferences.timeZone}
          policy={policy}
          onChange={creation.timelineAdjustable ? setWindowAdjustment : undefined}
        />
      ) : null}
      <Popover
        open
        modal={false}
        onOpenChange={(open, eventDetails) => {
          if (open) return;
          if (eventDetails.reason === "outside-press" || eventDetails.reason === "focus-out") {
            eventDetails.cancel();
            return;
          }
          if (dirty) eventDetails.cancel();
          requestClose();
        }}
      >
        <PopoverContent
          anchor={anchor}
          align="start"
          side="bottom"
          sideOffset={8}
          collisionPadding={8}
          sticky
          finalFocus={() => returnFocusRef.current && anchor}
          role="dialog"
          className="flex max-h-[calc(100dvh-2rem)] w-[min(42rem,calc(100vw-2rem))] max-w-none flex-col gap-0 overflow-hidden rounded-lg border border-primary p-0 ring-4 ring-ring/20"
          data-testid="compact-booking-dialog"
        >
          <PopoverHeader className="shrink-0 border-border border-b px-4 py-3 pr-12">
            <PopoverTitle>
              {t(maintenance ? "bookings.compact.maintenanceTitle" : "bookings.compact.bookingTitle")}
            </PopoverTitle>
            {maintenance ? (
              <PopoverDescription>{t("bookings.compact.maintenanceDescription")}</PopoverDescription>
            ) : null}
            {creation.target && (
              <InventoryItem name={creation.target.name} globalId={creation.target.globalId} compact size="xs" />
            )}
          </PopoverHeader>
          <Button
            type="button"
            variant="ghost"
            size="icon-sm"
            className="absolute top-3 right-3"
            aria-label={commonT("actions.close")}
            onClick={requestClose}
          >
            <XIcon aria-hidden="true" />
          </Button>
          <BookingForm
            mode="add"
            density="compact"
            fixedTimezone
            displayTimezone={preferences.timeZone}
            eventKind={creation.eventKind}
            initialTarget={creation.target}
            initialDate={creation.initialDate}
            initialWindow={creation.window}
            lockTarget={creation.lockTarget}
            pending={mutation.isPending}
            error={availabilityViolation && conflicts.length === 0 ? t("bookings.errors.overlap") : problem.message}
            conflicts={conflicts}
            conflictSeverity={canOverlapBookings && !isBookingConflictError(mutation.error) ? "warning" : "error"}
            outcomeUncertain={isBookingOutcomeUncertain(mutation.error)}
            submissionBlocked={
              checkingAvailability ||
              conflictBlocksSubmission ||
              isBookingConflictError(mutation.error) ||
              isBookingOutcomeUncertain(mutation.error)
            }
            windowAdjustment={windowAdjustment}
            onCancel={requestClose}
            onMoreOptions={maintenance ? undefined : openMoreOptions}
            onStateChange={updateFormState}
            onSubmit={async (submission) => {
              await mutation.mutateAsync(submission);
              closeCreation();
            }}
          />
        </PopoverContent>
      </Popover>
      <AlertDialog open={confirmClose || blocker.status === "blocked"} onOpenChange={(open) => !open && keepEditing()}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("bookings.compact.discardTitle")}</AlertDialogTitle>
            <AlertDialogDescription>{t("bookings.compact.discardDescription")}</AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel onClick={keepEditing}>{t("bookings.compact.keepEditing")}</AlertDialogCancel>
            <AlertDialogAction variant="destructive" onClick={discard}>
              {t("bookings.compact.discard")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </>
  );
}
