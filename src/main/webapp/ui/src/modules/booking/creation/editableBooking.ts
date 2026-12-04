import type { EditableBooking } from "./BookingForm";

/**
 * Whether the current user can edit `booking` inline: full details, edit permission, still confirmed, and a target
 * and time zone to edit it against.
 */
export function isEditableBooking<
  T extends { privacy: string; canEdit: boolean; state: string; target: unknown; timezone: unknown },
>(booking: T): booking is T & EditableBooking {
  return (
    booking.privacy === "full" &&
    booking.canEdit &&
    booking.state === "CONFIRMED" &&
    booking.target !== null &&
    booking.timezone !== null
  );
}
