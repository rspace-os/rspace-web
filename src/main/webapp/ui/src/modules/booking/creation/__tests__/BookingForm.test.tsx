import { Temporal } from "@js-temporal/polyfill";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  RouterProvider,
} from "@tanstack/react-router";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { type ReactNode, Suspense, useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { wrapWithRealI18n } from "@/__tests__/helpers/realI18n";
import { server } from "@/__tests__/mswServer";
import { BookingTimeFormatProvider } from "@/modules/booking/domain/bookingDisplayPreferences";
import { ALL_ISO_WEEKDAYS } from "@/modules/booking/domain/bookingOpeningHours";
import { type BookingWindowDraft, currentWallClock, formatWallClockTime } from "@/modules/booking/domain/bookingTime";
import bookingEnglish from "@/modules/common/i18n/locales/en-US/booking.json";
import { BookingForm, type BookingFormSubmission } from "../BookingForm";
import { cataloguePage, editableBooking, confocalTarget as target } from "./creationTestFixtures";

function renderForm(node: ReactNode) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const root = createRootRoute();
  const formRoute = createRoute({ getParentRoute: () => root, path: "/", component: () => node });
  const calendarRoute = createRoute({
    getParentRoute: () => root,
    path: "/booking/calendar",
    component: () => <h1>{"Calendar"}</h1>,
  });
  const router = createRouter({
    routeTree: root.addChildren([formRoute, calendarRoute]),
    history: createMemoryHistory({ initialEntries: ["/"] }),
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <Suspense fallback={null}>
        <RouterProvider router={router as never} />
      </Suspense>
    </QueryClientProvider>,
  );
}

describe("BookingForm", () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-08-01T00:00:00Z"));
  });
  it.each([
    ["H12", "en-GB", true, "Open: 02:00 pm–06:00 pm"],
    ["H24", "en-US", true, "Open: 14:00–18:00"],
    ["H12", "en-GB", false, "Open on this date: 08:00 am–12:00 pm"],
    ["H24", "en-US", false, "Open on this date: 08:00–12:00"],
  ] as const)(
    "uses %s over the %s browser clock for compact opening hours (uniform: %s)",
    async (timeFormat, browserLocale, uniform, expected) => {
      const OriginalDateTimeFormat = Intl.DateTimeFormat;
      // biome-ignore lint/complexity/useArrowFunction: Intl.DateTimeFormat is called with new.
      vi.spyOn(Intl, "DateTimeFormat").mockImplementation(function (locale, options) {
        return new OriginalDateTimeFormat(locale ?? browserLocale, options);
      });
      expect(formatWallClockTime("14:00")).toBe(browserLocale === "en-US" ? "02:00 PM" : "14:00");
      const initialTarget = {
        ...target,
        openingHours: (uniform ? ALL_ISO_WEEKDAYS : ([1] as const)).map((dayOfWeek) => ({
          dayOfWeek,
          start: "14:00",
          end: "18:00",
        })),
      };
      const startTime = uniform ? "14:00" : "09:00";
      renderForm(
        await wrapWithRealI18n(
          <BookingTimeFormatProvider timeFormat={timeFormat}>
            <BookingForm
              mode="add"
              eventKind="BOOKING"
              density="compact"
              displayTimezone={uniform ? "Europe/Berlin" : "America/New_York"}
              initialTarget={initialTarget}
              lockTarget
              initialWindow={{
                startDate: "2026-08-17",
                startTime,
                endDate: "2026-08-17",
                endTime: uniform ? "15:00" : "10:00",
              }}
              pending={false}
              onSubmit={vi.fn()}
            />
          </BookingTimeFormatProvider>,
          { resources: { booking: bookingEnglish }, defaultNS: "booking" },
        ),
      );

      expect(await screen.findByText(expected)).toBeVisible();
      expect(screen.getByLabelText("Start time")).toHaveValue(startTime);
      expect(screen.getByText("0/1,000 characters")).toBeVisible();
    },
  );

  afterEach(() => {
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  async function submitBookingWithStartTime(startTime: string) {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-08-17T12:00:00Z"));
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        displayTimezone="UTC"
        eventKind="BOOKING"
        initialTarget={target}
        initialWindow={{
          startDate: "2026-08-17",
          startTime,
          endDate: "2026-08-17",
          endTime: "13:00",
        }}
        pending={false}
        onSubmit={submit}
      />,
    );

    await user.click(await screen.findByRole("button", { name: "booking:bookings.form.submit" }));
    return submit;
  }

  it("warns, without blocking, when the entered window crosses a clock change", async () => {
    renderForm(
      <BookingForm
        mode="edit"
        booking={{
          ...editableBooking,
          start: Temporal.Instant.from("2026-10-24T10:00:00Z"),
          end: Temporal.Instant.from("2026-10-25T11:00:00Z"),
        }}
        configuration={target}
        pending={false}
        onSubmit={vi.fn()}
      />,
    );

    expect(await screen.findByRole("note")).toHaveTextContent("booking:bookings.clockChange.daylightSavingDays");
    expect(screen.getByRole("button", { name: "booking:bookings.form.save" })).toBeInTheDocument();
  });

  it("warns while adding a booking whose entered window crosses a clock change", async () => {
    const user = userEvent.setup();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={target}
        initialDate="2026-10-24"
        pending={false}
        onSubmit={vi.fn()}
      />,
    );

    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    await user.type(within(start).getByLabelText("booking:bookings.form.time"), "12:00");
    await user.clear(within(end).getByLabelText("booking:bookings.form.date"));
    await user.type(within(end).getByLabelText("booking:bookings.form.date"), "2026-10-25");
    await user.type(within(end).getByLabelText("booking:bookings.form.time"), "12:00");

    expect(await screen.findByRole("note")).toHaveTextContent("booking:bookings.clockChange.daylightSavingDays");
    expect(screen.getByRole("button", { name: "booking:bookings.form.submit" })).toBeEnabled();
  });

  it("uses refreshed edit policies without resetting entered fields", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    function Editor() {
      const [maximum, setMaximum] = useState(30);
      return (
        <>
          <button type="button" onClick={() => setMaximum(0)}>
            {"Refresh policy"}
          </button>
          <BookingForm
            mode="edit"
            booking={{
              ...editableBooking,
              start: Temporal.Instant.from("2026-08-17T07:00:00Z"),
              end: Temporal.Instant.from("2026-08-17T08:00:00Z"),
            }}
            configuration={{ ...target, maxBookingDurationMinutes: maximum }}
            pending={false}
            onSubmit={submit}
          />
        </>
      );
    }
    renderForm(<Editor />);
    const purpose = await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
    await user.type(purpose, " changed");
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    const endTime = within(end).getByLabelText("booking:bookings.form.time");
    await user.clear(endTime);
    await user.type(endTime, "10:30");
    await user.tab();
    expect(screen.getByText("booking:bookings.errors.maximumDurationLimit")).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Refresh policy" }));
    expect(screen.queryByText("booking:bookings.errors.maximumDurationLimit")).not.toBeInTheDocument();
    expect(purpose).toHaveValue("Imaging changed");
    expect(endTime).toHaveValue("10:30");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));
    expect(submit).toHaveBeenCalledWith(expect.objectContaining({ purpose: "Imaging changed" }));
  });

  it("round-trips an editable repeated-hour booking and renders a read-only item", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();

    renderForm(
      <BookingForm mode="edit" booking={editableBooking} configuration={target} pending={false} onSubmit={submit} />,
    );

    expect(await screen.findByText("Confocal microscope")).toBeVisible();
    expect(screen.queryByRole("combobox")).not.toBeInTheDocument();
    expect(screen.getByText("booking:bookings.form.openAllDay")).toBeVisible();
    expect(screen.getByRole("radio", { name: "booking:bookings.form.laterOccurrence" })).toBeChecked();
    expect(screen.getByText("booking:bookings.form.purposeCount")).toBeVisible();

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    expect(submit).toHaveBeenCalledOnce();
    expect(submit).toHaveBeenCalledWith(
      expect.objectContaining({
        window: { start: "2026-10-25T01:30:00Z", end: "2026-10-25T02:30:00Z" },
        target: expect.objectContaining({ globalId: "IN123" }),
      }),
    );
  });

  it("submits the inline form from an external button without rendering a footer", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();

    renderForm(
      <>
        <button type="submit" form="inline-booking">
          {"Save externally"}
        </button>
        <BookingForm
          mode="edit"
          layout="inline"
          formId="inline-booking"
          booking={editableBooking}
          configuration={target}
          pending={false}
          onSubmit={submit}
        />
      </>,
    );

    expect(await screen.findByRole("button", { name: "Save externally" })).toHaveAttribute("form", "inline-booking");
    expect(screen.queryByText("Confocal microscope")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "booking:bookings.form.save" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "booking:bookings.form.cancel" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Save externally" }));

    expect(submit).toHaveBeenCalledOnce();
  });

  it("opens an edit in the viewer's timezone, notes the instrument's times, and preserves stored instants", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();

    renderForm(
      <BookingForm
        mode="edit"
        displayTimezone="America/New_York"
        booking={editableBooking}
        configuration={{
          ...target,
          openingHours: target.openingHours.map((entry) => ({ ...entry, start: "08:00", end: "18:00" })),
        }}
        pending={false}
        onSubmit={submit}
      />,
    );

    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    expect(screen.getByText("booking:bookings.form.openingWindowsOnDate")).toBeVisible();
    expect(within(start).getByLabelText("booking:bookings.form.date")).toHaveValue("2026-10-24");
    expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveValue("21:30");
    expect(screen.getByRole("note")).toHaveTextContent("booking:bookings.form.instrumentTimes");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    expect(submit).toHaveBeenCalledWith(
      expect.objectContaining({
        window: { start: editableBooking.start.toString(), end: editableBooking.end.toString() },
      }),
    );
  });

  it("keeps the entered wall clock when the form timezone changes", async () => {
    const user = userEvent.setup();
    const stateChanged = vi.fn();

    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        displayTimezone="Europe/Berlin"
        initialTarget={{ ...target, timezone: "Asia/Tokyo" }}
        initialWindow={{ startDate: "2026-10-12", startTime: "03:00", endDate: "2026-10-12", endTime: "04:00" }}
        lockTarget
        pending={false}
        onStateChange={stateChanged}
        onSubmit={vi.fn()}
      />,
    );

    const startTime = await screen.findByLabelText("booking:bookings.form.startTime");
    expect(startTime).toHaveValue("03:00");
    expect(screen.getByRole("note")).toHaveTextContent("booking:bookings.form.instrumentTimes");
    expect(stateChanged).toHaveBeenLastCalledWith(
      expect.objectContaining({
        draft: expect.objectContaining({ startDate: "2026-10-12", startTime: "03:00", endTime: "04:00" }),
        window: { start: "2026-10-12T01:00:00Z", end: "2026-10-12T02:00:00Z" },
      }),
    );

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.editTimezone" }));
    const timezone = screen.getByRole("combobox", { name: "booking:bookings.form.startTimezone" });
    expect(timezone).toHaveValue("Europe/Berlin");
    await user.clear(timezone);
    await user.type(timezone, "Tokyo");
    await user.click(await screen.findByRole("option", { name: "Asia/Tokyo" }));

    // 03:00 now means 03:00 in Tokyo, the instrument's own zone, so the note goes. The end follows the start, and the
    // page sees the moved instants as Berlin wall clocks.
    expect(startTime).toHaveValue("03:00");
    expect(screen.getByRole("combobox", { name: "booking:bookings.form.endTimezone" })).toHaveValue("Asia/Tokyo");
    expect(screen.queryByRole("note")).not.toBeInTheDocument();
    expect(stateChanged).toHaveBeenLastCalledWith(
      expect.objectContaining({
        draft: expect.objectContaining({ startDate: "2026-10-11", startTime: "20:00", endTime: "21:00" }),
        window: { start: "2026-10-11T18:00:00Z", end: "2026-10-11T19:00:00Z" },
      }),
    );
  });

  it("reports the entered window for conflict checks before it meets the item's rules", async () => {
    const stateChanged = vi.fn();

    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        displayTimezone="Europe/Berlin"
        initialTarget={{
          ...target,
          openingHours: target.openingHours.map((entry) => ({ ...entry, start: "08:00", end: "09:00" })),
        }}
        initialWindow={{ startDate: "2026-10-12", startTime: "10:00", endDate: "2026-10-12", endTime: "11:00" }}
        lockTarget
        pending={false}
        onStateChange={stateChanged}
        onSubmit={vi.fn()}
      />,
    );

    await screen.findByLabelText("booking:bookings.form.startTime");
    expect(stateChanged).toHaveBeenLastCalledWith(
      expect.objectContaining({
        window: undefined,
        enteredWindow: { start: "2026-10-12T08:00:00Z", end: "2026-10-12T09:00:00Z" },
      }),
    );
    // Both endpoints are entered, so the broken rule is named without waiting for submission.
    expect(screen.getByText("booking:bookings.errors.openingHours")).toBeVisible();
  });

  it("reads the end in its own timezone once it is given one", async () => {
    const user = userEvent.setup();
    const stateChanged = vi.fn();

    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        displayTimezone="Europe/Berlin"
        initialTarget={{ ...target, timezone: "Asia/Tokyo" }}
        initialWindow={{ startDate: "2026-10-12", startTime: "03:00", endDate: "2026-10-12", endTime: "04:00" }}
        lockTarget
        pending={false}
        onStateChange={stateChanged}
        onSubmit={vi.fn()}
      />,
    );

    await user.click(await screen.findByRole("button", { name: "booking:bookings.form.editTimezone" }));
    expect(screen.getByRole("combobox", { name: "booking:bookings.form.startTimezone" })).toHaveValue("Europe/Berlin");
    const endZone = screen.getByRole("combobox", { name: "booking:bookings.form.endTimezone" });
    expect(endZone).toHaveValue("Europe/Berlin");
    await user.clear(endZone);
    await user.type(endZone, "New_York");
    await user.click(await screen.findByRole("option", { name: "America/New_York" }));

    // 03:00 Berlin to 04:00 New York: both entered times stay and only the end's instant moves.
    expect(screen.getByLabelText("booking:bookings.form.startTime")).toHaveValue("03:00");
    expect(screen.getByLabelText("booking:bookings.form.endTime")).toHaveValue("04:00");
    expect(stateChanged).toHaveBeenLastCalledWith(
      expect.objectContaining({ window: { start: "2026-10-12T01:00:00Z", end: "2026-10-12T08:00:00Z" } }),
    );

    const globe = screen.getByRole("button", { name: "booking:bookings.form.editTimezone" });
    expect(globe).toHaveAttribute("aria-expanded", "true");
    await user.click(globe);
    expect(screen.queryByRole("combobox", { name: "booking:bookings.form.startTimezone" })).not.toBeInTheDocument();
    expect(screen.queryByRole("combobox", { name: "booking:bookings.form.endTimezone" })).not.toBeInTheDocument();
  });

  it("prefills only the Calendar date and reports the missing window", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));

    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={target}
        initialDate="2026-08-17"
        pending={false}
        onSubmit={submit}
      />,
    );

    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    expect(within(start).getByLabelText("booking:bookings.form.date")).toHaveValue("2026-08-17");
    expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveValue("");
    expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveAttribute("step", "60");
    expect(within(end).getByLabelText("booking:bookings.form.date")).toHaveValue("2026-08-17");
    expect(screen.getByText("booking:bookings.form.openAllDay")).toBeVisible();

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(screen.getByText("booking:bookings.errors.windowRequired")).toBeVisible();
    const startTime = within(start).getByLabelText("booking:bookings.form.time");
    expect(startTime).toHaveAttribute("aria-invalid", "true");
    expect(startTime).toHaveAccessibleDescription("booking:bookings.errors.windowRequired");
    await waitFor(() => expect(startTime).toHaveFocus());
    expect(submit).not.toHaveBeenCalled();
  });

  it.each([
    [1, "60"],
    [15, "60"],
  ])("uses the configured %i-minute increment with whole-minute starts", async (increment, step) => {
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={{ ...target, slotGranularityMinutes: increment }}
        initialDate="2026-08-17"
        pending={false}
        onSubmit={vi.fn()}
      />,
    );

    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveAttribute("step", step);
    expect(within(end).getByLabelText("booking:bookings.form.time")).toHaveAttribute("step", "60");
  });

  it.each(["add", "edit"] as const)(
    "keeps typed %s-form starts and snaps the end to a duration multiple",
    async (mode) => {
      const user = userEvent.setup();
      const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
      server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
      const form =
        mode === "add" ? (
          <BookingForm
            mode="add"
            eventKind="BOOKING"
            initialTarget={{ ...target, slotGranularityMinutes: 10 }}
            initialDate="2026-08-17"
            pending={false}
            onSubmit={submit}
          />
        ) : (
          <BookingForm
            mode="edit"
            booking={{
              ...editableBooking,
              start: Temporal.Instant.from("2026-08-17T07:00:00Z"),
              end: Temporal.Instant.from("2026-08-17T08:00:00Z"),
            }}
            configuration={{ ...target, slotGranularityMinutes: 10 }}
            pending={false}
            onSubmit={submit}
          />
        );
      renderForm(form);

      const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
      const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
      const startTime = within(start).getByLabelText("booking:bookings.form.time");
      const endTime = within(end).getByLabelText("booking:bookings.form.time");
      if (mode === "edit") {
        await user.clear(startTime);
        await user.clear(endTime);
      }
      await user.type(startTime, "09:04");
      await user.tab();
      expect(startTime).toHaveValue("09:04");
      await user.type(endTime, "10:06");
      await user.tab();
      expect(endTime).toHaveValue("10:04");

      await user.click(
        screen.getByRole("button", {
          name: mode === "add" ? "booking:bookings.form.submit" : "booking:bookings.form.save",
        }),
      );
      if (mode === "add") {
        expect(screen.queryByText("booking:bookings.errors.durationMultiple")).not.toBeInTheDocument();
      }
      expect(screen.queryByText("booking:bookings.errors.granularity")).not.toBeInTheDocument();
      expect(submit).toHaveBeenCalledWith(
        expect.objectContaining({
          window: { start: "2026-08-17T07:04:00Z", end: "2026-08-17T08:04:00Z" },
        }),
      );
    },
  );

  it("supports a compact dialog with an initial window, dirty state, and controlled cancellation", async () => {
    const user = userEvent.setup();
    const cancel = vi.fn();
    const stateChanged = vi.fn();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));

    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        density="compact"
        initialTarget={{ ...target, slotGranularityMinutes: 10 }}
        lockTarget
        initialWindow={{
          startDate: "2026-08-17",
          startTime: "09:00",
          endDate: "2026-08-17",
          endTime: "10:00",
        }}
        pending={false}
        onCancel={cancel}
        onStateChange={stateChanged}
        onSubmit={vi.fn()}
      />,
    );

    expect(await screen.findByLabelText("booking:bookings.form.date")).toHaveValue("2026-08-17");
    expect(screen.queryByText("booking:bookings.form.item")).not.toBeInTheDocument();
    expect(screen.queryByText("Confocal microscope")).not.toBeInTheDocument();
    const startTime = screen.getByLabelText("booking:bookings.form.startTime");
    const endTime = screen.getByLabelText("booking:bookings.form.endTime");
    expect(startTime).toHaveValue("09:00");
    expect(startTime).toHaveAttribute("step", "60");
    expect(endTime).toHaveValue("10:00");
    await waitFor(() => expect(stateChanged).toHaveBeenLastCalledWith(expect.objectContaining({ dirty: false })));

    await user.clear(startTime);
    await user.type(startTime, "09:04");
    await user.tab();
    expect(startTime).toHaveValue("09:04");
    await user.clear(endTime);
    await user.type(endTime, "10:06");
    await user.tab();
    expect(endTime).toHaveValue("10:04");
    await user.type(screen.getByRole("textbox", { name: "booking:bookings.form.purpose" }), "Imaging");
    await waitFor(() =>
      expect(stateChanged).toHaveBeenLastCalledWith(expect.objectContaining({ dirty: true, purpose: "Imaging" })),
    );
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.cancel" }));
    expect(cancel).toHaveBeenCalledOnce();
  });

  it("applies a timeline adjustment to the window alone", async () => {
    const user = userEvent.setup();
    const stateChanged = vi.fn();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    const adjusted: BookingWindowDraft = {
      startDate: "2026-08-17",
      startTime: "11:00",
      endDate: "2026-08-17",
      endTime: "12:00",
    };
    function AdjustableForm() {
      const [adjustment, setAdjustment] = useState<BookingWindowDraft>();
      return (
        <>
          <button type="button" onClick={() => setAdjustment(adjusted)}>
            {"Adjust"}
          </button>
          <BookingForm
            mode="add"
            eventKind="BOOKING"
            density="compact"
            initialTarget={target}
            lockTarget
            initialWindow={{ startDate: "2026-08-17", startTime: "09:00", endDate: "2026-08-17", endTime: "10:00" }}
            windowAdjustment={adjustment}
            pending={false}
            onStateChange={stateChanged}
            onSubmit={vi.fn()}
          />
        </>
      );
    }
    renderForm(<AdjustableForm />);
    const purpose = await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
    await user.type(purpose, "Imaging");

    await user.click(screen.getByRole("button", { name: "Adjust" }));

    expect(screen.getByLabelText("booking:bookings.form.startTime")).toHaveValue("11:00");
    expect(screen.getByLabelText("booking:bookings.form.endTime")).toHaveValue("12:00");
    expect(purpose).toHaveValue("Imaging");
    await waitFor(() =>
      expect(stateChanged).toHaveBeenLastCalledWith(
        expect.objectContaining({
          dirty: true,
          purpose: "Imaging",
          target: expect.objectContaining({ globalId: target.globalId }),
          draft: expect.objectContaining({ startTime: "11:00", endTime: "12:00" }),
        }),
      ),
    );
  });

  it("issues one request for two submissions in the same render", async () => {
    const user = userEvent.setup();
    let release: (() => void) | undefined;
    const submit = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          release = resolve;
        }),
    );
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={target}
        initialDate="2026-08-17"
        pending={false}
        onSubmit={submit}
      />,
    );
    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    await user.type(within(start).getByLabelText("booking:bookings.form.time"), "09:00");
    await user.type(within(end).getByLabelText("booking:bookings.form.time"), "10:00");
    const button = screen.getByRole("button", { name: "booking:bookings.form.submit" });

    act(() => {
      fireEvent.click(button);
      fireEvent.click(button);
    });

    await waitFor(() => expect(submit).toHaveBeenCalledOnce());
    await act(async () => release?.());
  });

  it("uses today in the selected item timezone when no Calendar date exists", async () => {
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm mode="add" eventKind="BOOKING" initialTarget={target} pending={false} onSubmit={vi.fn()} />,
    );
    const expected = currentWallClock(new Date().toISOString(), target.timezone).date;
    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });

    expect(within(start).getByLabelText("booking:bookings.form.date")).toHaveValue(expected);
    expect(within(end).getByLabelText("booking:bookings.form.date")).toHaveValue(expected);
  });

  it("clears repeated-hour choices when the item timezone changes", async () => {
    const user = userEvent.setup();
    const paris = { ...target, configurationId: 8, targetId: 124, globalId: "IN124", timezone: "Europe/Paris" };
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([target, paris]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={target}
        initialDate="2026-10-25"
        pending={false}
        onSubmit={vi.fn()}
      />,
    );
    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    await user.type(within(start).getByLabelText("booking:bookings.form.time"), "02:30");
    await user.type(within(end).getByLabelText("booking:bookings.form.time"), "04:00");
    await user.click(screen.getByRole("radio", { name: "booking:bookings.form.earlierOccurrence" }));
    expect(screen.getByRole("radio", { name: "booking:bookings.form.earlierOccurrence" })).toBeChecked();

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.itemChoose" }));
    const options = await screen.findAllByRole("option", { name: "booking:bookings.form.itemOption" });
    await user.click(options[1]);

    expect(screen.getByRole("radio", { name: "booking:bookings.form.earlierOccurrence" })).not.toBeChecked();
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));
    expect(screen.getByText("booking:bookings.errors.occurrenceRequired")).toBeVisible();
  });

  it("canonicalizes a blank purpose to null and prevents duplicate submits", async () => {
    const user = userEvent.setup();
    let release: (() => void) | undefined;
    const submit = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          release = resolve;
        }),
    );
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={target}
        initialDate="2026-08-17"
        pending={false}
        onSubmit={submit}
      />,
    );
    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    await user.type(within(start).getByLabelText("booking:bookings.form.time"), "09:00");
    await user.type(within(end).getByLabelText("booking:bookings.form.time"), "10:00");
    const button = screen.getByRole("button", { name: "booking:bookings.form.submit" });

    await user.dblClick(button);

    expect(submit).toHaveBeenCalledOnce();
    expect(submit).toHaveBeenCalledWith(expect.objectContaining({ purpose: null }));
    expect(button).toBeDisabled();
    await act(async () => release?.());
  });

  it("shows the maximum and blocks an over-limit booking", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        initialTarget={{ ...target, maxBookingDurationMinutes: 60 }}
        initialDate="2026-08-17"
        pending={false}
        onSubmit={submit}
      />,
    );
    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    expect(screen.getByText("booking:bookings.form.maximumDuration")).toBeVisible();
    await user.type(within(start).getByLabelText("booking:bookings.form.time"), "09:00");
    await user.type(within(end).getByLabelText("booking:bookings.form.time"), "10:05");

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));
    expect(screen.getByText("booking:bookings.errors.maximumDurationLimit")).toBeVisible();
    expect(submit).not.toHaveBeenCalled();
  });

  it("blocks an already-started booking even when its end is in the future", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-08-17T12:00:00Z"));
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    const stateChanged = vi.fn();
    const pastStart = new Date(Date.now() - 60 * 60_000);
    const futureEnd = new Date(Date.now() + 30 * 60_000);
    const start = currentWallClock(pastStart.toISOString(), "UTC");
    const end = currentWallClock(futureEnd.toISOString(), "UTC");
    const clockTime = ({ minute }: { minute: number }) =>
      `${String(Math.floor(minute / 60)).padStart(2, "0")}:${String(minute % 60).padStart(2, "0")}`;
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));

    renderForm(
      <BookingForm
        mode="add"
        displayTimezone="UTC"
        eventKind="BOOKING"
        initialTarget={target}
        initialWindow={{
          startDate: start.date,
          startTime: clockTime(start),
          endDate: end.date,
          endTime: clockTime(end),
        }}
        pending={false}
        onStateChange={stateChanged}
        onSubmit={submit}
      />,
    );

    await waitFor(() =>
      expect(stateChanged).toHaveBeenLastCalledWith(expect.objectContaining({ window: expect.anything() })),
    );
    expect(await screen.findByRole("alert")).toHaveTextContent("booking:bookings.warnings.past");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));
    const startDate = within(screen.getByRole("group", { name: "booking:bookings.form.start" })).getByLabelText(
      "booking:bookings.form.date",
    );
    expect(startDate).toHaveFocus();
    expect(startDate).toHaveAttribute("aria-invalid", "true");
    expect(startDate).toHaveAccessibleDescription("booking:bookings.warnings.past");
    expect(submit).not.toHaveBeenCalled();
  });

  it("blocks a booking that starts exactly now", async () => {
    const submit = await submitBookingWithStartTime("12:00");

    expect(screen.getByRole("alert")).toHaveTextContent("booking:bookings.warnings.past");
    expect(submit).not.toHaveBeenCalled();
  });

  it("leaves an end-only edit of an already-started booking to the server's state transition check", async () => {
    vi.setSystemTime(new Date("2026-10-25T02:00:00Z"));
    const user = userEvent.setup();
    const submit = vi.fn(async () => undefined);
    renderForm(
      <BookingForm
        mode="edit"
        displayTimezone="UTC"
        booking={editableBooking}
        configuration={target}
        pending={false}
        onSubmit={submit}
      />,
    );
    const end = await screen.findByRole("group", { name: "booking:bookings.form.end" });
    const time = within(end).getByLabelText("booking:bookings.form.time");
    await user.clear(time);
    await user.type(time, "03:30");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    expect(screen.queryByText("booking:bookings.warnings.past")).not.toBeInTheDocument();
    expect(submit).toHaveBeenCalledOnce();
  });

  it("rechecks the clock when submitting a previously future start", async () => {
    const user = userEvent.setup();
    const submit = vi.fn(async () => undefined);
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        displayTimezone="UTC"
        eventKind="BOOKING"
        initialTarget={target}
        initialWindow={{ startDate: "2026-08-17", startTime: "12:00", endDate: "2026-08-17", endTime: "13:00" }}
        pending={false}
        onSubmit={submit}
      />,
    );
    const button = await screen.findByRole("button", { name: "booking:bookings.form.submit" });
    await user.click(button);
    expect(submit).toHaveBeenCalledOnce();
    vi.setSystemTime(new Date("2026-08-17T12:00:00Z"));

    await user.click(button);

    expect(screen.getByRole("alert")).toHaveTextContent("booking:bookings.warnings.past");
    expect(submit).toHaveBeenCalledOnce();
  });

  it("blocks moving a future booking's interval into the past", async () => {
    vi.setSystemTime(new Date("2026-10-25T01:00:00Z"));
    const user = userEvent.setup();
    const submit = vi.fn(async () => undefined);
    renderForm(
      <BookingForm
        mode="edit"
        displayTimezone="UTC"
        booking={editableBooking}
        configuration={target}
        pending={false}
        onSubmit={submit}
      />,
    );
    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const time = within(start).getByLabelText("booking:bookings.form.time");
    await user.clear(time);
    await user.type(time, "00:30");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    expect(screen.getByRole("alert")).toHaveTextContent("booking:bookings.warnings.past");
    const startDate = within(start).getByLabelText("booking:bookings.form.date");
    expect(startDate).toHaveFocus();
    expect(startDate).toHaveAttribute("aria-invalid", "true");
    expect(time).toHaveAccessibleDescription("booking:bookings.warnings.past");
    expect(submit).not.toHaveBeenCalled();
  });

  it("does not warn when a booking starts strictly in the future", async () => {
    const submit = await submitBookingWithStartTime("12:05");

    expect(screen.queryByText("booking:bookings.warnings.past")).not.toBeInTheDocument();
    expect(submit).toHaveBeenCalledOnce();
  });

  it("shows save errors and guidance when the outcome is uncertain", async () => {
    renderForm(
      await wrapWithRealI18n(
        <BookingForm
          mode="edit"
          booking={editableBooking}
          configuration={target}
          pending={false}
          error="RSpace could not confirm whether the booking was saved."
          outcomeUncertain
          onSubmit={vi.fn()}
        />,
        { resources: { booking: bookingEnglish }, defaultNS: "booking" },
      ),
    );

    const alert = await screen.findByRole("alert");
    expect(alert).toMatchTextContent("RSpace could not confirm whether the booking was saved.");
    expect(alert).toMatchTextContent(
      "Check your bookings before starting another booking to avoid creating a duplicate.",
    );
    expect(within(alert).getByRole("link", { name: "Check My Bookings" })).toHaveAttribute(
      "href",
      "/booking/my-bookings?period=upcoming",
    );
  });

  it("allows maintenance to span local dates", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));

    renderForm(
      <BookingForm
        mode="add"
        displayTimezone="UTC"
        eventKind="MAINTENANCE"
        initialTarget={{
          ...target,
          timezone: "UTC",
          openingHours: ALL_ISO_WEEKDAYS.map((dayOfWeek) => ({ dayOfWeek, start: "08:00", end: "18:00" })),
        }}
        initialWindow={{
          startDate: "2026-08-17",
          startTime: "22:00",
          endDate: "2026-08-18",
          endTime: "02:00",
        }}
        pending={false}
        onSubmit={submit}
      />,
    );

    const submitButton = await screen.findByRole("button", { name: "booking:bookings.form.submitMaintenance" });
    expect(screen.queryByText("booking:bookings.errors.openingHours")).not.toBeInTheDocument();
    await user.click(submitButton);
    expect(submit).toHaveBeenCalledWith(
      expect.objectContaining({
        eventKind: "MAINTENANCE",
        window: { start: "2026-08-17T22:00:00Z", end: "2026-08-18T02:00:00Z" },
      }),
    );
  });

  it.each(["stacked", "inline"] as const)("explains an unchanged policy mismatch in the %s layout", async (layout) => {
    renderForm(
      <BookingForm
        mode="edit"
        booking={editableBooking}
        configuration={{ ...target, maxBookingDurationMinutes: 30 }}
        layout={layout}
        pending={false}
        onSubmit={async () => undefined}
      />,
    );
    expect(await screen.findByRole("status")).toHaveTextContent("booking:bookings.form.policyMismatchPurpose");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("preserves maintenance exemptions from duration and opening hours rules", async () => {
    renderForm(
      <BookingForm
        mode="edit"
        booking={{ ...editableBooking, kind: "MAINTENANCE" }}
        configuration={{ ...target, maxBookingDurationMinutes: 30, openingHours: [] }}
        pending={false}
        onSubmit={async () => undefined}
      />,
    );
    await screen.findByRole("textbox", { name: "booking:bookings.form.notes" });
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it.each([
    ["MAINTENANCE", "booking:bookings.form.submitMaintenance", true],
    ["BOOKING", "booking:bookings.form.submit", false],
  ] as const)("applies closed weekdays to a %s", async (eventKind, submitName, accepted) => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));

    renderForm(
      <BookingForm
        mode="add"
        displayTimezone="UTC"
        eventKind={eventKind}
        // 2026-08-22 is a Saturday.
        initialTarget={{
          ...target,
          timezone: "UTC",
          openingHours: target.openingHours.filter((entry) =>
            [1, 2, 3, 4, 5].some((dayOfWeek) => dayOfWeek === entry.dayOfWeek),
          ),
        }}
        initialWindow={{ startDate: "2026-08-22", startTime: "10:00", endDate: "2026-08-22", endTime: "11:00" }}
        pending={false}
        onSubmit={submit}
      />,
    );

    await user.click(await screen.findByRole("button", { name: submitName }));
    if (accepted) {
      expect(submit).toHaveBeenCalledOnce();
      expect(screen.queryByText("booking:bookings.errors.openingHours")).not.toBeInTheDocument();
    } else {
      expect(submit).not.toHaveBeenCalled();
      expect(screen.getByText("booking:bookings.errors.openingHours")).toBeVisible();
      expect(screen.getByText("booking:bookings.form.closedOnDate")).toBeVisible();
    }
  });

  it("reads an all-day item as open all day from another timezone", async () => {
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        displayTimezone="America/New_York"
        initialTarget={target}
        initialDate="2026-08-17"
        pending={false}
        onSubmit={vi.fn()}
      />,
    );

    expect(await screen.findByText("booking:bookings.form.openAllDay")).toBeVisible();
    expect(screen.queryByText("booking:bookings.form.openingWindowsOnDate")).not.toBeInTheDocument();
  });

  it.each([
    // 2026-08-17 is a Monday and 2026-08-18 a Tuesday.
    ["an open day in the item's own timezone", "UTC", [1, 2, 3, 4, 5, 6], "2026-08-17", "openAllDayOnDate"],
    [
      "a day spanning two open days in the item's timezone",
      "Europe/Berlin",
      [1, 2, 3, 4, 5],
      "2026-08-18",
      "openAllDayOnDate",
    ],
    [
      "a day that starts on a closed day in the item's timezone",
      "Europe/Berlin",
      [1, 2, 3, 4, 5],
      "2026-08-17",
      "openingWindowsOnDate",
    ],
  ])("summarizes %s on an item closed on some weekdays", async (_, displayTimezone, openDays, initialDate, summary) => {
    server.use(http.get("/api/v2/booking-catalogue", () => HttpResponse.json(cataloguePage([]))));
    renderForm(
      <BookingForm
        mode="add"
        eventKind="BOOKING"
        displayTimezone={displayTimezone}
        initialTarget={{
          ...target,
          timezone: "UTC",
          openingHours: target.openingHours.filter((entry) => openDays.includes(entry.dayOfWeek)),
        }}
        initialDate={initialDate}
        pending={false}
        onSubmit={vi.fn()}
      />,
    );

    expect(await screen.findByText(`booking:bookings.form.${summary}`)).toBeVisible();
    expect(screen.queryByText("booking:bookings.form.openAllDay")).not.toBeInTheDocument();
  });

  it("allows an unchanged over-limit interval on a purpose-only edit", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    renderForm(
      <BookingForm
        mode="edit"
        booking={editableBooking}
        configuration={{ ...target, maxBookingDurationMinutes: 30 }}
        pending={false}
        onSubmit={submit}
      />,
    );

    expect(screen.queryByText("booking:bookings.errors.maximumDurationLimit")).not.toBeInTheDocument();
    await user.type(await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" }), " updated");
    await user.click(await screen.findByRole("button", { name: "booking:bookings.form.save" }));
    expect(submit).toHaveBeenCalledWith(
      expect.objectContaining({
        purpose: "Imaging updated",
        window: { start: editableBooking.start.toString(), end: editableBooking.end.toString() },
      }),
    );
  });

  it("preserves off-grid original endpoints during a purpose-only edit", async () => {
    const user = userEvent.setup();
    const submit = vi.fn<(submission: BookingFormSubmission) => Promise<void>>().mockResolvedValue();
    renderForm(
      <BookingForm
        mode="edit"
        booking={{
          ...editableBooking,
          start: Temporal.Instant.from("2026-08-17T07:02:00Z"),
          end: Temporal.Instant.from("2026-08-17T08:02:00Z"),
        }}
        configuration={{ ...target, slotGranularityMinutes: 10 }}
        pending={false}
        onSubmit={submit}
      />,
    );

    const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    const startTime = within(start).getByLabelText("booking:bookings.form.time");
    const endTime = within(end).getByLabelText("booking:bookings.form.time");
    await user.click(startTime);
    await user.tab();
    expect(startTime).toHaveValue("09:02");
    await user.click(endTime);
    await user.tab();
    expect(endTime).toHaveValue("10:02");

    await user.type(screen.getByRole("textbox", { name: "booking:bookings.form.purpose" }), " updated");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    expect(submit).toHaveBeenCalledWith(
      expect.objectContaining({
        window: { start: "2026-08-17T07:02:00Z", end: "2026-08-17T08:02:00Z" },
        purpose: "Imaging updated",
      }),
    );
  });
});
