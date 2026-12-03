import { createFileRoute, redirect } from "@tanstack/react-router";
import BookingInlineEditForm, { canOpenBookingEdit } from "@/modules/booking/pages/bookings/BookingInlineEditForm";

export const Route = createFileRoute("/booking/calendar/bookings/$id/edit/")({
  beforeLoad: async ({ context, params }) => {
    if (await canOpenBookingEdit(context.queryClient, params.id)) return;
    throw redirect({ to: "/booking/calendar/bookings/$id", params, replace: true });
  },
  component: BookingInlineEditForm,
});
