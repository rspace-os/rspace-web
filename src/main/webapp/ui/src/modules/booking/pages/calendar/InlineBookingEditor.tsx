import { useMutation, useQueryClient } from "@tanstack/react-query";
import type { ShouldBlockFn } from "@tanstack/react-router";
import { isEqual } from "es-toolkit";
import * as React from "react";
import { useTranslation } from "react-i18next";
import { useBookableItemConfiguration } from "@/modules/booking/creation/BookableItemPicker";
import {
  BookingForm,
  type BookingFormState,
  type BookingFormSubmission,
  type EditableBooking,
} from "@/modules/booking/creation/BookingForm";
import { bookingProblemKey, isBookingOutcomeUncertain } from "@/modules/booking/creation/useCreateBooking";
import {
  type BookingListDocument,
  bookingEditMutationOptions,
  isBookingOverlapError,
} from "@/modules/booking/domain/booking";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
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
  onClose,
}: {
  event: BookingListDocument & EditableBooking;
  timezone: string;
  onClose: () => void;
}) {
  const { t } = useTranslation(["booking", "common"]);
  const queryClient = useQueryClient();
  const [dirty, setDirty] = React.useState(false);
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
  const updateOptions = getUpdateBookingMutationOptions(queryClient);
  const editOptions = bookingEditMutationOptions(queryClient, event);
  const mutation = useMutation({
    mutationFn: (submission: BookingFormSubmission) => editOptions.mutationFn(submission),
    onSuccess: async (updated, _variables, onMutateResult, mutationContext) => {
      if (updated) {
        await updateOptions.onSuccess?.(
          updated,
          { id: event.id, data: {}, headers: { "If-Match": `"${event.version}"` } },
          onMutateResult,
          mutationContext,
        );
      }
      await Promise.all([
        invalidateListBookings(queryClient, undefined, { cancelRefetch: false }),
        invalidateGetBooking(queryClient, event.id, undefined, { cancelRefetch: false }),
      ]);
      onClose();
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
        await Promise.all([invalidateListBookings(queryClient), invalidateGetBooking(queryClient, event.id)]);
      }
      await editOptions.onError(error);
    },
  });
  useDirtyNavigationGuard({
    dirty,
    pending: mutation.isPending,
    shouldBlockNavigation: leavesCalendarEditor,
  });
  const mutationHasError = React.useRef(false);
  if (event !== initialEvent && !mutation.isPending) {
    setEvent(initialEvent);
    if (!isBookingOutcomeUncertain(mutation.error)) setFormEvent(initialEvent);
  }
  mutationHasError.current = mutation.isError;
  const resetMutation = mutation.reset;
  const clearMutationErrorOnChange = React.useCallback(
    (state: BookingFormState) => {
      setDirty(state.dirty);
      if (!mutationHasError.current) return;
      mutationHasError.current = false;
      resetMutation();
    },
    [resetMutation],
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
  return (
    <div className="flex max-h-[min(22rem,45vh)] flex-col border-border border-t">
      <BookingForm
        key={formEvent.version}
        mode="edit"
        density="compact"
        displayTimezone={timezone}
        booking={formEvent}
        configuration={configuration.data}
        pending={mutation.isPending}
        error={
          mutation.error
            ? t(
                isBookingOutcomeUncertain(mutation.error)
                  ? "bookings.errors.outcomeUncertain"
                  : bookingProblemKey(mutation.error),
              )
            : undefined
        }
        submissionBlocked={isBookingOverlapError(mutation.error)}
        onStateChange={clearMutationErrorOnChange}
        onCancel={() => {
          mutation.reset();
          onClose();
        }}
        onSubmit={(submission) => mutation.mutateAsync(submission)}
      />
    </div>
  );
}
