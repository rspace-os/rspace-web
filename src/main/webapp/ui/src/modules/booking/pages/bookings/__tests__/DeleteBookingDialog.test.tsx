import { QueryClient, QueryClientProvider, useQuery } from "@tanstack/react-query";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import type { ComponentProps, ReactNode } from "react";
import type * as v from "valibot";
import { describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { server } from "@/__tests__/mswServer";
import { fetchBooking } from "@/modules/booking/domain/booking";
import { getGetBookingQueryKey, getListBookingsQueryKey } from "@/modules/common/api/v2/generated/bookings/bookings";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type { BookingsReadSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { DeleteBookingDialog } from "../DeleteBookingDialog";

const cancelledBooking = {
  createdBy: null,
  kind: "BOOKING",
  canViewConfiguration: true,
  location: null,
  id: 41,
  version: 1,
  target: {
    relationTo: "instruments",
    value: { id: 12, name: "Scope", deleted: false },
    globalId: "IN12",
  },
  timezone: "Europe/Berlin",
  start: "2026-08-17T06:00:00Z",
  end: "2026-08-17T07:00:00Z",
  state: "CANCELLED",
  privacy: "full",
  purpose: null,
  cancellationReason: null,
  bookedBy: "Ada Lovelace",
  canEdit: true,
  canCancel: false,
  createdAt: "2026-08-17T00:00:00Z",
  updatedAt: "2026-08-17T00:00:00Z",
} as const;

const confirmedBookingDetails = {
  ...cancelledBooking,
  version: 0,
  state: "CONFIRMED",
  kind: "BOOKING",
  canCancel: true,
  canViewConfiguration: true,
  location: null,
} satisfies v.InferInput<typeof BookingsReadSchema>;

const cancelledBookingDetails = {
  ...cancelledBooking,
  kind: "BOOKING",
  canViewConfiguration: true,
  location: null,
} satisfies v.InferInput<typeof BookingsReadSchema>;

function renderDialog(
  onDeleted = vi.fn(),
  iconOnly = false,
  eventKind: "BOOKING" | "MAINTENANCE" = "BOOKING",
  extraProps: Partial<ComponentProps<typeof DeleteBookingDialog>> = {},
) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  queryClient.setQueryData(getListBookingsQueryKey(), { docs: [] });
  const result = render(
    <DeleteBookingDialog
      bookingId={41}
      bookingVersion={0}
      itemName="Confocal microscope"
      period="08:00–09:00"
      eventKind={eventKind}
      iconOnly={iconOnly}
      onDeleted={onDeleted}
      {...extraProps}
    />,
    {
      wrapper: ({ children }: { children: ReactNode }) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      ),
    },
  );
  return { ...result, queryClient, onDeleted };
}

function ActiveBookingHarness({ onDeleted }: { onDeleted: ComponentProps<typeof DeleteBookingDialog>["onDeleted"] }) {
  const { data: booking } = useQuery({
    queryKey: getGetBookingQueryKey(41),
    queryFn: ({ signal }) => fetchBooking(41, signal),
    retry: false,
  });

  if (!booking) return null;

  return (
    <>
      <p role="status">{booking.state}</p>
      {booking.state === "CONFIRMED" && booking.canCancel && (
        <DeleteBookingDialog
          bookingId={booking.id}
          bookingVersion={booking.version}
          itemName="Confocal microscope"
          period="08:00–09:00"
          onDeleted={onDeleted}
        />
      )}
    </>
  );
}

function renderActiveBooking(onDeleted: ComponentProps<typeof DeleteBookingDialog>["onDeleted"]) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

  return render(
    <QueryClientProvider client={queryClient}>
      <ActiveBookingHarness onDeleted={onDeleted} />
    </QueryClientProvider>,
  );
}

describe("DeleteBookingDialog", () => {
  it("opens from its icon-only trigger", async () => {
    const user = userEvent.setup();
    renderDialog(vi.fn(), true);

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(screen.getByRole("alertdialog")).toBeVisible();
  });

  it("cancels without a request and returns focus to the trigger", async () => {
    const user = userEvent.setup();
    let requests = 0;
    server.use(
      http.patch("/api/v2/bookings/41", () => {
        requests += 1;
        return HttpResponse.json(cancelledBooking);
      }),
    );
    renderDialog();

    const trigger = screen.getByRole("button", { name: "booking:bookings.actions.cancel" });
    await user.click(trigger);
    await user.click(screen.getByRole("button", { name: "booking:bookings.cancelDialog.keep" }));

    expect(requests).toBe(0);
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(trigger).toHaveFocus();
  });

  it("sends one exact PATCH, blocks duplicate actions, invalidates, and calls onDeleted", async () => {
    const user = userEvent.setup();
    let resolveRequest: (() => void) | undefined;
    const waiting = new Promise<void>((resolve) => {
      resolveRequest = resolve;
    });
    const requests: Request[] = [];
    server.use(
      http.patch("/api/v2/bookings/41", async ({ request }) => {
        requests.push(request.clone());
        await waiting;
        return HttpResponse.json(cancelledBooking);
      }),
    );
    const { queryClient, onDeleted } = renderDialog();
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const confirm = screen.getByRole("button", { name: "booking:bookings.actions.cancel" });
    const cancel = screen.getByRole("button", { name: "booking:bookings.cancelDialog.keep" });
    await user.click(confirm);

    expect(confirm).toBeDisabled();
    expect(confirm).toHaveAttribute("aria-busy", "true");
    expect(cancel).toBeDisabled();
    await user.click(confirm);
    expect(requests).toHaveLength(1);

    resolveRequest?.();
    await screen.findByRole("button", { name: "booking:bookings.actions.cancel" });
    expect(await requests[0].json()).toEqual({ state: "CANCELLED" });
    expect(requests[0].method).toBe("PATCH");
    expect(requests[0].headers.get("Authorization")).toMatch(/^Bearer .+/);
    expect(requests[0].headers.get("If-Match")).toBe('"0"');
    expect(queryClient.getQueryState(getListBookingsQueryKey())?.isInvalidated).toBe(true);
    expect(queryClient.getQueryState(getListBookingsQueryKey())?.isInvalidated).toBe(true);

    expect(onDeleted).toHaveBeenCalledOnce();
  });

  it("trims a reason into the cancellation PATCH and omits whitespace-only reasons", async () => {
    const user = userEvent.setup();
    const requests: Request[] = [];
    server.use(
      http.patch("/api/v2/bookings/41", async ({ request }) => {
        requests.push(request.clone());
        return HttpResponse.json({ ...cancelledBooking, cancellationReason: "Needs recalibration" });
      }),
    );
    renderDialog();

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    await user.type(
      screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" }),
      "  Needs recalibration  ",
    );
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await screen.findByRole("button", { name: "booking:bookings.actions.cancel" })).toBeVisible();
    expect(await requests[0].json()).toEqual({ state: "CANCELLED", cancellationReason: "Needs recalibration" });

    server.use(
      http.patch("/api/v2/bookings/41", async ({ request }) => {
        requests.push(request.clone());
        return HttpResponse.json(cancelledBooking);
      }),
    );
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    await user.type(screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" }), "   ");
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await requests[1].json()).toEqual({ state: "CANCELLED" });
  });

  it("keeps the typed reason after a failed request and shows reason validation errors", async () => {
    const user = userEvent.setup();
    server.use(
      http.patch("/api/v2/bookings/41", () =>
        HttpResponse.json<ApiV2Problem>(
          {
            title: "Booking request failed",
            status: 400,
            code: "errors.booking.timeSlotBooking.cancellationReason.length",
            detail: "Too long",
          },
          { status: 400 },
        ),
      ),
    );
    renderDialog();

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const reason = screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" });
    await user.type(reason, "A reason");
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("booking:bookings.errors.cancellationReasonLength");
    expect(reason).toHaveValue("A reason");
  });

  it("does not retry after a stale response and preserves the reason", async () => {
    const user = userEvent.setup();
    let requests = 0;
    server.use(
      http.patch("/api/v2/bookings/41", () => {
        requests += 1;
        return HttpResponse.json<ApiV2Problem>(
          {
            title: "Booking request failed",
            status: 412,
            code: "errors.booking.timeSlotBooking.concurrentModification",
            detail: "stale",
          },
          { status: 412 },
        );
      }),
    );
    renderDialog();

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const reason = screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" });
    await user.type(reason, "Changed equipment");
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("booking:bookings.errors.deleteStale");
    expect(reason).toHaveValue("Changed equipment");
    expect(requests).toBe(1);
  });

  it("issues one request for two confirmations in the same render", async () => {
    const user = userEvent.setup();
    let requests = 0;
    server.use(
      http.patch("/api/v2/bookings/41", () => {
        requests += 1;
        return HttpResponse.json(cancelledBooking);
      }),
    );
    const { onDeleted } = renderDialog();
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const confirm = screen.getByRole("button", { name: "booking:bookings.actions.cancel" });

    act(() => {
      fireEvent.click(confirm);
      fireEvent.click(confirm);
    });

    await waitFor(() => expect(onDeleted).toHaveBeenCalledOnce());
    expect(requests).toBe(1);
  });

  it.each([
    [403, "errors.api.v2.forbidden", "booking:bookings.errors.deleteForbidden"],
    [409, "errors.booking.timeSlotBooking.state.transition", "booking:bookings.errors.deleteStale"],
    [412, "errors.booking.timeSlotBooking.concurrentModification", "booking:bookings.errors.deleteStale"],
  ])("shows local text for a %s cancellation failure", async (status, code, message) => {
    const user = userEvent.setup();
    server.use(
      http.patch("/api/v2/bookings/41", () =>
        HttpResponse.json<ApiV2Problem>(
          { title: "Booking request failed", status, code, detail: "Do not display this" },
          { status },
        ),
      ),
    );
    const { queryClient } = renderDialog();
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(message);
    expect(screen.getByRole("alert")).not.toHaveTextContent("Do not display this");
    expect(screen.getByRole("alertdialog")).toBeVisible();
    if (status !== 403) {
      expect(queryClient.getQueryState(getListBookingsQueryKey())?.isInvalidated).toBe(true);
      expect(queryClient.getQueryState(getListBookingsQueryKey())?.isInvalidated).toBe(true);
    }
  });

  it("keeps an accessible dialog open after an unknown failure", async () => {
    const user = userEvent.setup();
    server.use(http.patch("/api/v2/bookings/41", () => HttpResponse.error()));
    renderDialog();
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    await expectAccessible(document.body);
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("booking:bookings.errors.deleteGeneric");
    expect(screen.getByRole("alertdialog")).toBeVisible();
  });

  it.each(["network", "server"])(
    "refreshes active booking details and keeps generic feedback after a %s failure",
    async (failure) => {
      const user = userEvent.setup();
      let detailRequests = 0;
      server.use(
        http.get("/api/v2/bookings/41", () => {
          detailRequests += 1;
          return HttpResponse.json(confirmedBookingDetails);
        }),
        http.patch("/api/v2/bookings/41", () => {
          if (failure === "network") return HttpResponse.error();
          return HttpResponse.json<ApiV2Problem>(
            {
              title: "Booking request failed",
              status: 500,
              code: "errors.api.v2.server.error",
              detail: "Do not display this",
            },
            { status: 500 },
          );
        }),
      );
      const onDeleted = vi.fn();
      renderActiveBooking(onDeleted);
      await screen.findByText("CONFIRMED");
      const initialDetailRequests = detailRequests;

      await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
      const dialog = screen.getByRole("alertdialog");
      await user.click(within(dialog).getByRole("button", { name: "booking:bookings.actions.cancel" }));

      const alert = await screen.findByRole("alert");
      expect(alert).toHaveTextContent("booking:bookings.errors.deleteGeneric");
      expect(alert).not.toHaveTextContent("Do not display this");
      await waitFor(() => expect(detailRequests).toBeGreaterThan(initialDetailRequests));
      expect(screen.getByText("CONFIRMED")).toBeVisible();
      expect(screen.getByRole("alertdialog")).toBeVisible();
      expect(onDeleted).not.toHaveBeenCalled();
      expect(screen.queryByText("booking:bookings.details.bookingCancelled")).not.toBeInTheDocument();
    },
  );

  it("shows a committed cancellation after a failed response is refetched", async () => {
    const user = userEvent.setup();
    let detailRequests = 0;
    let committed = false;
    server.use(
      http.get("/api/v2/bookings/41", () => {
        detailRequests += 1;
        return HttpResponse.json(committed ? cancelledBookingDetails : confirmedBookingDetails);
      }),
      http.patch("/api/v2/bookings/41", () => {
        committed = true;
        return HttpResponse.json<ApiV2Problem>(
          {
            title: "Booking request failed",
            status: 500,
            code: "errors.api.v2.server.error",
            detail: "Do not display this",
          },
          { status: 500 },
        );
      }),
    );
    const onDeleted = vi.fn();
    renderActiveBooking(onDeleted);
    await screen.findByText("CONFIRMED");
    const initialDetailRequests = detailRequests;

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const dialog = screen.getByRole("alertdialog");
    await user.click(within(dialog).getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(await screen.findByText("CANCELLED")).toBeVisible();
    await waitFor(() => expect(detailRequests).toBeGreaterThan(initialDetailRequests));
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "booking:bookings.actions.cancel" })).not.toBeInTheDocument();
    expect(onDeleted).not.toHaveBeenCalled();
    expect(screen.queryByText("booking:bookings.details.bookingCancelled")).not.toBeInTheDocument();
  });

  it("uses maintenance-specific cancellation wording", async () => {
    const user = userEvent.setup();
    renderDialog(vi.fn(), false, "MAINTENANCE");

    await user.click(screen.getByRole("button", { name: "booking:bookings.details.cancelMaintenance" }));

    const dialog = screen.getByRole("alertdialog");
    expect(dialog).toMatchTextContent("booking:bookings.details.cancelMaintenanceDescription");
    expect(screen.getByRole("heading")).toHaveTextContent("booking:bookings.details.cancelMaintenanceTitle");
    expect(within(dialog).getByRole("button", { name: "booking:bookings.cancelDialog.keepMaintenance" })).toBeVisible();
    expect(within(dialog).getByRole("button", { name: "booking:bookings.details.cancelMaintenance" })).toBeVisible();
  });

  it("names the booking and period, and offers to keep the booking rather than a second Cancel", async () => {
    const user = userEvent.setup();
    renderDialog();

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    const dialog = screen.getByRole("alertdialog");
    expect(dialog).toMatchTextContent("booking:bookings.cancelDialog.description");
    expect(dialog).not.toMatchTextContent("booking:bookings.details.cancelDescription");
    expect(within(dialog).getByRole("button", { name: "booking:bookings.cancelDialog.keep" })).toBeVisible();
    expect(within(dialog).queryByRole("button", { name: "common:actions.cancel" })).not.toBeInTheDocument();
  });

  it("falls back to the generic description without an item name and period", async () => {
    const user = userEvent.setup();
    renderDialog(vi.fn(), false, "BOOKING", { itemName: "", period: "" });

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(screen.getByRole("alertdialog")).toMatchTextContent("booking:bookings.details.cancelDescription");
  });

  it("can be opened and closed by its caller without rendering a trigger", async () => {
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    const { rerender } = renderDialog(vi.fn(), false, "BOOKING", { open: false, onOpenChange });

    expect(screen.queryByRole("button", { name: "booking:bookings.actions.cancel" })).not.toBeInTheDocument();
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();

    rerender(
      <DeleteBookingDialog
        bookingId={41}
        bookingVersion={0}
        itemName="Confocal microscope"
        period="08:00–09:00"
        open
        onOpenChange={onOpenChange}
        onDeleted={vi.fn()}
      />,
    );
    const dialog = await screen.findByRole("alertdialog");
    await user.click(within(dialog).getByRole("button", { name: "booking:bookings.cancelDialog.keep" }));

    expect(onOpenChange).toHaveBeenLastCalledWith(false);
  });

  it("clears the reason whenever an uncontrolled dialog is reopened", async () => {
    const user = userEvent.setup();
    renderDialog();

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const reason = screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" });
    await user.type(reason, "Do not keep this");
    await user.click(screen.getByRole("button", { name: "booking:bookings.cancelDialog.keep" }));
    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));

    expect(screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" })).toHaveValue("");
  });

  it("clears the reason on a controlled closed-to-open transition", async () => {
    const user = userEvent.setup();
    const { rerender } = renderDialog(vi.fn(), false, "BOOKING", { open: false });
    const props = {
      bookingId: 41,
      bookingVersion: 0,
      itemName: "Confocal microscope",
      period: "08:00–09:00",

      onDeleted: vi.fn(),
      onOpenChange: vi.fn(),
    } satisfies ComponentProps<typeof DeleteBookingDialog>;

    rerender(<DeleteBookingDialog {...props} open />);
    const reason = await screen.findByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" });
    await user.type(reason, "Do not keep this");
    rerender(<DeleteBookingDialog {...props} open={false} />);
    rerender(<DeleteBookingDialog {...props} open />);

    expect(screen.getByRole("textbox", { name: "booking:bookings.cancelDialog.reasonLabel" })).toHaveValue("");
  });
});
