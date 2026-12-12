import { useQueryClient } from "@tanstack/react-query";
import { CalendarX2Icon } from "lucide-react";
import { type ComponentProps, useId, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { type BookingMutation, cancelBooking } from "@/modules/booking/domain/booking";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  invalidateCountBookings,
  invalidateGetBooking,
  invalidateListBookings,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import type { BookingEventKind } from "@/modules/common/api/v2/generated/models/bookingEventKind";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/modules/common/ui/alert-dialog";
import { Button } from "@/modules/common/ui/button";
import { Textarea } from "@/modules/common/ui/textarea";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/modules/common/ui/tooltip";

const CANCELLATION_REASON_MAX_LENGTH = 500;

type DeleteBookingDialogProps = {
  bookingId: number;
  bookingVersion: number;
  /** Named in the booking confirmation together with `period`; generic text is used when either is empty. */
  itemName?: string;
  period?: string;

  eventKind?: BookingEventKind;
  iconOnly?: boolean;
  triggerVariant?: "outline" | "destructive";
  /**
   * Opens the dialog from outside, for example from a menu item that unmounts when its menu
   * closes. No trigger is rendered in this mode, so pass `finalFocus` to say where focus returns.
   */
  open?: boolean;
  onOpenChange?: (open: boolean) => void;
  finalFocus?: ComponentProps<typeof AlertDialogContent>["finalFocus"];
  /** Receives the cancelled booking, whose version a later restore must send. */
  onDeleted: (cancelled: BookingMutation) => void | Promise<void>;
};

type DeleteErrorKey =
  | "bookings.errors.cancellationReasonLength"
  | "bookings.errors.cancellationReasonRequiresCancel"
  | "bookings.errors.deleteGeneric"
  | "bookings.errors.deleteForbidden"
  | "bookings.errors.deleteStale";

function deleteErrorKey(error: unknown): DeleteErrorKey {
  if (!(error instanceof ApiV2ProblemError)) return "bookings.errors.deleteGeneric";
  if (error.status === 403 || error.code === "errors.api.v2.forbidden") {
    return "bookings.errors.deleteForbidden";
  }
  if (
    error.status === 412 ||
    error.code === "errors.booking.timeSlotBooking.concurrentModification" ||
    error.code === "errors.booking.timeSlotBooking.state.transition"
  )
    return "bookings.errors.deleteStale";
  if (error.code === "errors.booking.timeSlotBooking.cancellationReason.length") {
    return "bookings.errors.cancellationReasonLength";
  }
  if (error.code === "errors.booking.timeSlotBooking.cancellationReason.requiresCancel") {
    return "bookings.errors.cancellationReasonRequiresCancel";
  }
  return "bookings.errors.deleteGeneric";
}

export function DeleteBookingDialog({
  bookingId,
  bookingVersion,
  itemName,
  period,
  eventKind = "BOOKING",
  iconOnly = false,
  triggerVariant = "destructive",
  open: controlledOpen,
  onOpenChange,
  finalFocus,
  onDeleted,
}: DeleteBookingDialogProps) {
  const { t } = useTranslation(["booking", "common"]);
  const queryClient = useQueryClient();
  // A synchronous single-request guard: a second confirmation in the same render cannot see `isDeleting` yet.
  const activeRequest = useRef(false);
  const controlled = controlledOpen !== undefined;
  const [uncontrolledOpen, setUncontrolledOpen] = useState(false);
  const open = controlledOpen ?? uncontrolledOpen;
  const setOpen = (nextOpen: boolean) => {
    if (!controlled) setUncontrolledOpen(nextOpen);
    onOpenChange?.(nextOpen);
  };
  const [isDeleting, setIsDeleting] = useState(false);
  const [announcement, setAnnouncement] = useState("");
  // Counts closed-to-open transitions, controlled ones included; each opening mounts a fresh body without the last
  // reason or error.
  const [opening, setOpening] = useState({ open, count: 0 });
  if (opening.open !== open) setOpening({ open, count: open ? opening.count + 1 : opening.count });
  const maintenance = eventKind === "MAINTENANCE";
  const cancelLabel = maintenance ? t("bookings.details.cancelMaintenance") : t("bookings.actions.cancel");

  const invalidateBookingQueries = async () => {
    await Promise.all([
      invalidateListBookings(queryClient),
      invalidateCountBookings(queryClient),
      invalidateGetBooking(queryClient, bookingId),
    ]);
  };

  function cancelDescription(): string {
    if (maintenance) return t("bookings.details.cancelMaintenanceDescription");
    if (itemName && period) return t("bookings.cancelDialog.description", { itemName, period });
    return t("bookings.details.cancelDescription");
  }

  const handleDelete = async (reason: string, setErrorKey: (key: DeleteErrorKey | null) => void) => {
    if (activeRequest.current) return;
    activeRequest.current = true;
    setIsDeleting(true);
    setErrorKey(null);
    try {
      const cancelled = await cancelBooking(bookingId, bookingVersion, reason);
      await invalidateBookingQueries();
      await onDeleted(cancelled);
      setAnnouncement(
        maintenance ? t("bookings.details.maintenanceCancelled") : t("bookings.details.bookingCancelled"),
      );
      setOpen(false);
    } catch (error) {
      const nextErrorKey = deleteErrorKey(error);
      setErrorKey(nextErrorKey);
      try {
        await invalidateBookingQueries();
      } catch {
        setErrorKey("bookings.errors.deleteGeneric");
      }
    } finally {
      activeRequest.current = false;
      setIsDeleting(false);
    }
  };

  return (
    <AlertDialog open={open} onOpenChange={(nextOpen) => !activeRequest.current && setOpen(nextOpen)}>
      {!controlled &&
        (iconOnly ? (
          <Tooltip>
            <TooltipTrigger render={<span className="inline-flex" tabIndex={-1} />}>
              <AlertDialogTrigger
                disabled={isDeleting}
                render={<Button type="button" size="icon-lg" variant={triggerVariant} aria-label={cancelLabel} />}
              >
                <CalendarX2Icon aria-hidden="true" />
              </AlertDialogTrigger>
            </TooltipTrigger>
            <TooltipContent role="tooltip">{cancelLabel}</TooltipContent>
          </Tooltip>
        ) : (
          <AlertDialogTrigger
            disabled={isDeleting}
            render={<Button type="button" size="sm" variant={triggerVariant} />}
          >
            {cancelLabel}
          </AlertDialogTrigger>
        ))}
      <AlertDialogContent finalFocus={finalFocus}>
        <DeleteBookingDialogBody
          key={opening.count}
          maintenance={maintenance}
          description={cancelDescription()}
          cancelLabel={cancelLabel}
          isDeleting={isDeleting}
          onConfirm={handleDelete}
        />
      </AlertDialogContent>
      <p role="status" aria-live="polite" className="sr-only">
        {announcement}
      </p>
    </AlertDialog>
  );
}

function DeleteBookingDialogBody({
  maintenance,
  description,
  cancelLabel,
  isDeleting,
  onConfirm,
}: {
  maintenance: boolean;
  description: string;
  cancelLabel: string;
  isDeleting: boolean;
  onConfirm: (reason: string, setErrorKey: (key: DeleteErrorKey | null) => void) => Promise<void>;
}) {
  const { t } = useTranslation(["booking", "common"]);
  const [errorKey, setErrorKey] = useState<DeleteErrorKey | null>(null);
  const [reason, setReason] = useState("");
  const reasonId = useId();
  const reasonHintId = `${reasonId}-hint`;
  const reasonCountId = `${reasonId}-count`;

  return (
    <>
      <AlertDialogHeader>
        <AlertDialogTitle>
          {maintenance ? t("bookings.details.cancelMaintenanceTitle") : t("bookings.cancelDialog.title")}
        </AlertDialogTitle>
        <AlertDialogDescription>{description}</AlertDialogDescription>
      </AlertDialogHeader>
      <div className="space-y-2">
        <label className="text-sm font-medium" htmlFor={reasonId}>
          {t("bookings.cancelDialog.reasonLabel")}
        </label>
        <Textarea
          id={reasonId}
          value={reason}
          maxLength={CANCELLATION_REASON_MAX_LENGTH}
          rows={3}
          aria-describedby={`${reasonHintId} ${reasonCountId}`}
          onChange={(event) => setReason(event.currentTarget.value)}
        />
        <div className="flex items-start justify-between gap-3 text-xs text-muted-foreground">
          <p id={reasonHintId}>
            {maintenance ? t("bookings.cancelDialog.maintenanceReasonHint") : t("bookings.cancelDialog.reasonHint")}
          </p>
          <span id={reasonCountId} className="shrink-0" aria-live="polite">
            {t("bookings.cancelDialog.reasonCount", { count: reason.length, max: CANCELLATION_REASON_MAX_LENGTH })}
          </span>
        </div>
      </div>
      {errorKey && (
        <p role="alert" className="text-sm text-destructive">
          {t(errorKey)}
        </p>
      )}
      <AlertDialogFooter>
        <AlertDialogCancel disabled={isDeleting}>
          {maintenance ? t("bookings.cancelDialog.keepMaintenance") : t("bookings.cancelDialog.keep")}
        </AlertDialogCancel>
        <AlertDialogAction
          type="button"
          variant="destructive"
          disabled={isDeleting}
          aria-busy={isDeleting}
          onClick={() => void onConfirm(reason, setErrorKey)}
        >
          {cancelLabel}
        </AlertDialogAction>
      </AlertDialogFooter>
    </>
  );
}
