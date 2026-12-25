import { Temporal } from "@js-temporal/polyfill";
import { createMemoryHistory, createRootRoute, createRouter, RouterContextProvider } from "@tanstack/react-router";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import type { BookingListDocument } from "@/modules/booking/domain/booking";
import { bookingListDocument } from "@/modules/booking/domain/bookingAgendaFixtures";
import { BookingSummaryList } from "./BookingSummaryList";

function booking(id: number, hour: number): BookingListDocument {
  return bookingListDocument({
    id,
    target: {
      relationTo: "instruments",
      value: { id, name: `Instrument ${id}`, deleted: false, parentContainer: null },
      globalId: `IN${id}`,
    },
    start: Temporal.Instant.from(`2026-09-24T${String(hour).padStart(2, "0")}:00:00.000Z`),
    end: Temporal.Instant.from(`2026-09-24T${String(hour + 1).padStart(2, "0")}:00:00.000Z`),
  });
}

describe("BookingSummaryList", () => {
  it("keeps an open summary open when the bookings change", async () => {
    const user = userEvent.setup();
    const router = createRouter({ routeTree: createRootRoute(), history: createMemoryHistory() });
    const bookings = [1, 2, 3, 4, 5, 6].map((id) => booking(id, id + 6));
    const { rerender } = render(
      <RouterContextProvider router={router}>
        <BookingSummaryList bookings={bookings} timeZone="Europe/Berlin" />
      </RouterContextProvider>,
    );

    const summary = screen.getByText("Instrument 1").closest("summary");
    if (!summary) throw new Error("Expected a booking summary");
    await user.click(summary);
    expect(summary.closest("details")).toHaveAttribute("open");

    rerender(
      <RouterContextProvider router={router}>
        <BookingSummaryList bookings={[...bookings, booking(7, 14)]} timeZone="Europe/Berlin" />
      </RouterContextProvider>,
    );

    expect(screen.getByText("Instrument 1").closest("details")).toHaveAttribute("open");
  });
});
