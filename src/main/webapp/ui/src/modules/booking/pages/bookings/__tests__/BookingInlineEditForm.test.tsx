import { Temporal } from "@js-temporal/polyfill";
import { bookingQueryOptions } from "@/modules/booking/domain/booking";
import { getSearchCalendarEventsQueryKey } from "@/modules/common/api/v2/generated/booking-calendar/booking-calendar";
import { getSearchBookingCatalogueQueryKey } from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type { ListBookings200 } from "@/modules/common/api/v2/generated/models/listBookings200";
import { getGetMyBookingPreferencesQueryKey } from "@/modules/common/api/v2/generated/users/users";
import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { RouterProvider } from "@tanstack/react-router";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { Suspense } from "react";
import { afterAll, beforeAll, describe, expect, it, vi } from "vitest";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import { bookableItemFixtures, collectionPage } from "../../bookable-items/mocks/bookableItemsMocks";
import { inheritedBrowserBookingPreferences } from "../../preferences/bookingPreferencesFixtures";
import { canOpenBookingEdit } from "../BookingInlineEditForm";
import { bookingEventFixture, createBookingEventTestRouter } from "./bookingEventTestHarness";
import { bookingConfigurationResponse, bookingScheduleHandler, ResizeObserverStub } from "./bookingFormTestHarness";

beforeAll(() => vi.stubGlobal("ResizeObserver", ResizeObserverStub));
afterAll(() => vi.unstubAllGlobals());

const document = {
  ...bookingEventFixture,
  version: 7,
  target: {
    ...bookingEventFixture.target,
    value: { id: 123, name: "Confocal microscope", deleted: false },
  },
  start: "2026-10-19T08:00:00Z",
  end: "2026-10-19T10:00:00Z",
};

function renderEdit(scheduleBookings: readonly unknown[] = [], preferences = inheritedBrowserBookingPreferences) {
  server.use(oauthTokenHandler(), bookingScheduleHandler(scheduleBookings));
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  queryClient.setQueryData(getGetMyBookingPreferencesQueryKey(), preferences);
  const router = createBookingEventTestRouter("/booking/calendar/bookings/41/edit");
  return {
    ...render(
      <QueryClientProvider client={queryClient}>
        <Suspense fallback={null}>
          <RouterProvider router={router as never} />
        </Suspense>
      </QueryClientProvider>,
    ),
    router,
    queryClient,
  };
}

describe("BookingInlineEditForm", () => {
  it.each(["duration", "opening hours", "increment"])(
    "uses current %s rules only when reserved times change",
    async (rule) => {
      const user = userEvent.setup();
      const patches: unknown[] = [];
      const booking = {
        ...document,
        ...(rule === "increment" ? { start: document.start.replace(":00:00Z", ":02:00Z") } : {}),
      };
      const configuration = {
        ...bookableItemFixtures[0],
        ...(rule === "duration" ? { maxBookingDurationMinutes: 60 } : {}),
        ...(rule === "opening hours"
          ? { openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "11:00", end: "17:00" })) }
          : {}),
        ...(rule === "increment" ? { slotGranularityMinutes: 10 } : {}),
      };
      server.use(
        oauthTokenHandler(),
        http.get("/api/v2/bookings/41", () => HttpResponse.json(booking)),
        http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([configuration]))),
        http.patch("/api/v2/bookings/41", async ({ request }) => {
          patches.push(await request.json());
          return HttpResponse.json({ ...document, version: 8, purpose: "Updated purpose" });
        }),
      );
      renderEdit();
      const purpose = await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
      expect(screen.getByText("booking:bookings.form.policyMismatchPurpose")).toHaveAttribute("role", "status");
      await user.clear(purpose);
      await user.type(purpose, "Updated purpose");
      const end = within(
        screen.getByRole("group", {
          name: rule === "increment" ? "booking:bookings.form.start" : "booking:bookings.form.end",
        }),
      ).getByLabelText("booking:bookings.form.time");
      const originalTime = end.getAttribute("value");
      await user.clear(end);
      await user.type(end, "12:45");
      if (rule !== "increment") await user.tab();
      await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));
      expect(patches).toEqual([]);
      expect(screen.queryByText("booking:bookings.form.policyMismatchPurpose")).not.toBeInTheDocument();
      const invalidEnd = within(screen.getByRole("group", { name: "booking:bookings.form.end" })).getByLabelText(
        "booking:bookings.form.time",
      );
      expect(invalidEnd).toHaveAttribute("aria-invalid", "true");
      await user.clear(end);
      await user.type(end, originalTime ?? "");
      await user.tab();
      expect(screen.getByText("booking:bookings.form.policyMismatchPurpose")).toHaveAttribute("role", "status");
      await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));
      await waitFor(() => expect(patches).toEqual([{ purpose: "Updated purpose" }]));
      expect(await screen.findByText("booking:bookings.feedback.eventUpdated")).toBeVisible();
    },
  );

  it("saves a compliant reschedule after a maximum duration reduction", async () => {
    const user = userEvent.setup();
    const patches: unknown[] = [];
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/bookings/41", () => HttpResponse.json(document)),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(collectionPage([{ ...bookableItemFixtures[0], maxBookingDurationMinutes: 60 }])),
      ),
      http.patch("/api/v2/bookings/41", async ({ request }) => {
        const patch = await request.json();
        patches.push(patch);
        return HttpResponse.json({ ...document, version: 8, end: "2026-10-19T09:00:00Z" });
      }),
    );
    renderEdit();
    await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
    const end = within(screen.getByRole("group", { name: "booking:bookings.form.end" })).getByLabelText(
      "booking:bookings.form.time",
    );
    await user.clear(end);
    await user.type(
      end,
      new Date("2026-10-19T09:00:00Z").toLocaleTimeString("en-GB", {
        hour: "2-digit",
        minute: "2-digit",
        hourCycle: "h23",
      }),
    );
    await user.tab();
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));
    // A changed end sends the start with it.
    await waitFor(() => expect(patches).toEqual([{ start: "2026-10-19T08:00:00Z", end: "2026-10-19T09:00:00Z" }]));
    expect(await screen.findByText("booking:bookings.feedback.eventUpdated")).toBeVisible();
  });

  it.each([
    { revoked: "item access", hideTarget: false },
    { revoked: "booking target", hideTarget: true },
  ])("removes calendar focus but keeps success after a background refresh revokes $revoked", async ({ hideTarget }) => {
    let saved = false;
    let revoked = false;
    server.use(
      http.get("/api/v2/bookings/41", () =>
        HttpResponse.json({
          ...document,
          purpose: saved ? "Updated imaging" : document.purpose,
          canViewConfiguration: !(revoked && !hideTarget),
          target: revoked && hideTarget ? null : document.target,
        }),
      ),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", () => {
        saved = true;
        return HttpResponse.json({ ...document, version: 8, purpose: "Updated imaging" });
      }),
    );
    const user = userEvent.setup();
    const { queryClient } = renderEdit();
    const purpose = await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
    await user.clear(purpose);
    await user.type(purpose, "Updated imaging");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    const notices = await screen.findByRole("list", { name: "common:tableList.alerts.label" });
    expect(within(notices).getByRole("link", { name: "booking:bookings.feedback.focusOnCalendar" })).toBeVisible();
    const successMessage = within(notices).getByText("booking:bookings.feedback.eventUpdated");

    revoked = true;
    await act(async () => {
      await queryClient.invalidateQueries({ queryKey: bookingQueryOptions(41).queryKey });
    });

    await waitFor(() => expect(within(notices).queryByRole("link")).not.toBeInTheDocument());
    expect(successMessage).toBeVisible();
  });

  it("omits calendar focus when the refreshed booking revokes item access", async () => {
    let saved = false;
    server.use(
      http.get("/api/v2/bookings/41", () =>
        HttpResponse.json({
          ...document,
          purpose: saved ? "Updated imaging" : document.purpose,
          canViewConfiguration: !saved,
        }),
      ),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", () => {
        saved = true;
        return HttpResponse.json({ ...document, version: 8, purpose: "Updated imaging" });
      }),
    );
    const user = userEvent.setup();
    renderEdit();
    const purpose = await screen.findByRole("textbox", { name: "booking:bookings.form.purpose" });
    await user.clear(purpose);
    await user.type(purpose, "Updated imaging");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    const notices = await screen.findByRole("list", { name: "common:tableList.alerts.label" });
    expect(within(notices).getByText("booking:bookings.feedback.eventUpdated")).toBeVisible();
    expect(within(notices).queryByRole("link")).not.toBeInTheDocument();
  });

  it("saves changed fields against the frozen version and returns to the mounted readout", async () => {
    let current = {
      ...document,
      version: document.version as number,
      purpose: document.purpose as string,
      state: document.state as "CONFIRMED" | "CANCELLED",
      cancellationReason: document.cancellationReason as string | null,
      canEdit: document.canEdit as boolean,
      canCancel: document.canCancel as boolean,
    };
    let reads = 0;
    let patch: Request | undefined;
    const scheduleRequests: Request[] = [];
    server.use(
      http.get("/api/v2/bookings/:id", ({ params }) => {
        reads += 1;
        return HttpResponse.json(params.id === "41" ? current : { ...document, id: Number(params.id) });
      }),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", async ({ request }) => {
        patch = request.clone();
        const body = (await request.json()) as { state?: string; cancellationReason?: string };
        current =
          body.state === "CANCELLED"
            ? {
                ...current,
                version: 9,
                state: "CANCELLED",
                cancellationReason: body.cancellationReason ?? null,
                canEdit: false,
                canCancel: false,
              }
            : { ...current, version: 8, purpose: "Updated imaging" };
        return HttpResponse.json(current);
      }),
    );
    const { router, queryClient } = renderEdit();
    const calendarKey = [
      ...getSearchCalendarEventsQueryKey({
        start: Temporal.Instant.from(document.start),
        end: Temporal.Instant.from(document.end),
        page: 1,
        limit: 100,
      }),
      "calendarEvents",
    ];
    const catalogueKey = getSearchBookingCatalogueQueryKey({ page: 1, limit: 20 });
    for (const key of [calendarKey, catalogueKey]) {
      queryClient.setQueryDefaults(key, { staleTime: 30_000 });
      queryClient.setQueryData(key, { docs: [], page: 1, limit: 100 });
    }
    server.use(
      http.get("/api/v2/bookings", ({ request }) => {
        scheduleRequests.push(request);
        return HttpResponse.json<ListBookings200>({ docs: [], page: 1, limit: 100, hasNextPage: false });
      }),
    );
    const user = userEvent.setup();

    const purpose = await screen.findByDisplayValue("Cell imaging");
    const itemInformation = await screen.findByRole("complementary", {
      name: "booking:bookings.itemInformation.title",
    });
    expect(within(itemInformation).getByText("Confocal microscope")).toBeVisible();
    expect(within(itemInformation).getByText("booking:bookings.itemInformation.open")).toBeVisible();
    expect(screen.getByRole("heading", { name: "booking:bookings.details.edit.title" })).toHaveFocus();
    await user.clear(purpose);
    await user.type(purpose, "Updated imaging");
    const scheduleReadsBeforeSave = scheduleRequests.length;
    expect(queryClient.getQueryState(calendarKey)?.isInvalidated).toBe(false);
    expect(queryClient.getQueryState(catalogueKey)?.isInvalidated).toBe(false);
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    await waitFor(() => expect(router.state.location.pathname).toBe("/booking/calendar/bookings/41"));
    expect(await screen.findByText("Updated imaging")).toBeVisible();
    expect(patch?.headers.get("If-Match")).toBe('"7"');
    expect(await patch?.json()).toEqual({ purpose: "Updated imaging" });
    expect(reads).toBe(2);
    expect(scheduleRequests).toHaveLength(scheduleReadsBeforeSave);
    expect(scheduleRequests.filter((request) => request.signal.aborted)).toEqual([]);
    expect(queryClient.getQueryState(calendarKey)?.isInvalidated).toBe(true);
    expect(queryClient.getQueryState(catalogueKey)?.isInvalidated).toBe(true);
    const notices = screen.getByRole("list", { name: "common:tableList.alerts.label" });
    expect(within(notices).getByText("booking:bookings.feedback.eventUpdated")).toBeVisible();
    expect(within(notices).getByRole("link", { name: "booking:bookings.feedback.focusOnCalendar" })).toBeVisible();
    expect(
      within(notices).queryByRole("link", { name: "booking:bookings.feedback.viewDetails" }),
    ).not.toBeInTheDocument();

    act(() => {
      void router.navigate({ to: "/booking/calendar/bookings/$id", params: { id: "42" } });
    });
    expect(await screen.findByText("Cell imaging")).toBeVisible();
    expect(screen.queryByRole("list", { name: "common:tableList.alerts.label" })).not.toBeInTheDocument();
    act(() => {
      void router.navigate({ to: "/booking/calendar/bookings/$id", params: { id: "41" } });
    });
    expect(await screen.findByText("Updated imaging")).toBeVisible();

    await user.click(screen.getByRole("button", { name: "booking:bookings.actions.cancel" }));
    const cancelButtons = screen.getAllByRole("button", { name: "booking:bookings.actions.cancel" });
    await user.click(cancelButtons[cancelButtons.length - 1]);
    await waitFor(() => expect(screen.getByText("booking:bookings.details.cancelled")).toHaveFocus());
    expect(screen.queryByRole("list", { name: "common:tableList.alerts.label" })).not.toBeInTheDocument();
  });

  it("does not announce a no-op save as a change", async () => {
    let patchRequests = 0;
    server.use(
      http.get("/api/v2/bookings/41", () => HttpResponse.json(document)),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", () => {
        patchRequests += 1;
        return HttpResponse.json(document);
      }),
    );
    const { router } = renderEdit();
    const user = userEvent.setup();

    const save = await screen.findByRole("button", { name: "booking:bookings.form.save" });
    await waitFor(() => expect(save).toBeEnabled());
    await user.click(save);

    await waitFor(() => expect(router.state.location.pathname).toBe("/booking/calendar/bookings/41"));
    expect(await screen.findByRole("heading", { name: "booking:bookings.details.title" })).toBeVisible();
    expect(patchRequests).toBe(0);
    expect(screen.queryByRole("list", { name: "common:tableList.alerts.label" })).not.toBeInTheDocument();
  });

  it("submits the acknowledged timeline range and omits the unchanged purpose from the patch", async () => {
    let patch: Request | undefined;
    server.use(
      http.get("/api/v2/bookings/41", () => HttpResponse.json(document)),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", async ({ request }) => {
        patch = request.clone();
        return HttpResponse.json({
          ...document,
          version: 8,
          start: "2026-10-19T08:01:00Z",
          end: "2026-10-19T10:01:00Z",
        });
      }),
    );
    const { router } = renderEdit([document], {
      ...inheritedBrowserBookingPreferences,
      timezoneMode: "CUSTOM",
      customTimezone: "Europe/Berlin",
      overridden: true,
    });
    const user = userEvent.setup();

    await screen.findByDisplayValue("Cell imaging");
    screen.getByRole("button", { name: "booking:dayTimeline.vertical.moveDraft" }).focus();
    await user.keyboard("{ArrowDown}");

    const start = screen.getByRole("group", { name: "booking:bookings.form.start" });
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    await waitFor(() => {
      expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveValue("10:01");
      expect(within(end).getByLabelText("booking:bookings.form.time")).toHaveValue("12:01");
    });
    const save = screen.getByRole("button", { name: "booking:bookings.form.save" });
    await waitFor(() => expect(save).toBeEnabled());
    await user.click(save);

    await waitFor(() => expect(router.state.location.pathname).toBe("/booking/calendar/bookings/41"));
    expect(patch?.headers.get("If-Match")).toBe('"7"');
    expect(await patch?.json()).toEqual({ start: "2026-10-19T08:01:00Z", end: "2026-10-19T10:01:00Z" });
    expect(await screen.findByText("booking:bookings.feedback.eventUpdated")).toBeVisible();
  });

  it("keeps the draft and permanently blocks save after a conflict without refetching", async () => {
    let reads = 0;
    server.use(
      http.get("/api/v2/bookings/41", () => {
        reads += 1;
        return HttpResponse.json(document);
      }),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", () =>
        HttpResponse.json<ApiV2Problem>(
          {
            title: "Booking request failed",
            status: 412,
            code: "errors.booking.timeSlotBooking.concurrentModification",
            detail: "stale",
          },
          { status: 412 },
        ),
      ),
    );
    renderEdit();
    const user = userEvent.setup();
    const purpose = await screen.findByDisplayValue("Cell imaging");
    await user.clear(purpose);
    await user.type(purpose, "Keep this draft");
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.save" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toMatchTextContent("booking:bookings.details.edit.conflict");
    expect(alert).toHaveFocus();
    expect(screen.getByDisplayValue("Keep this draft")).toBeVisible();
    expect(screen.getByRole("button", { name: "booking:bookings.form.save" })).toBeDisabled();
    expect(reads).toBe(1);
  });

  it.each([
    [409, "errors.booking.timeSlotBooking.overlap", "booking:bookings.errors.overlap"],
    [500, "errors.api.v2.internal", "booking:bookings.errors.outcomeUncertain"],
  ])("retains a %i save error until the draft changes", async (status, code, message) => {
    server.use(
      http.get("/api/v2/bookings/41", () => HttpResponse.json(document)),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
      http.patch("/api/v2/bookings/41", () =>
        HttpResponse.json<ApiV2Problem>(
          { title: "Booking request failed", status, code, detail: "save failed" },
          { status },
        ),
      ),
    );
    renderEdit();
    const user = userEvent.setup();
    const purpose = await screen.findByDisplayValue("Cell imaging");
    await user.type(purpose, " updated");
    const save = screen.getByRole("button", { name: "booking:bookings.form.save" });
    await user.click(save);
    await waitFor(() => expect(save).toHaveAttribute("aria-busy", "false"));
    expect(screen.getByRole("alert")).toHaveTextContent(message);
    if (status === 409) expect(save).toBeDisabled();
    await user.type(purpose, " again");
    await waitFor(() => expect(screen.queryByRole("alert")).not.toBeInTheDocument());
    expect(save).toBeEnabled();
  });

  it("lists the event a server buffer rejection names, explains the buffer, and focuses the alert", async () => {
    server.use(
      http.patch("/api/v2/bookings/41", () =>
        HttpResponse.json(
          {
            title: "Booking request failed",
            detail: "save failed",
            status: 409,
            code: "errors.booking.timeSlotBooking.buffer",
            conflict: { id: 59, kind: "BOOKING", start: "2026-10-19T10:00:00Z", end: "2026-10-19T11:00:00Z" },
            bufferBeforeMinutes: 0,
            bufferAfterMinutes: 30,
          },
          { status: 409, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
      http.get("/api/v2/bookings/41", () => HttpResponse.json(document)),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
      ),
    );
    renderEdit();
    const user = userEvent.setup();
    const purpose = await screen.findByDisplayValue("Cell imaging");
    await user.type(purpose, " updated");
    const save = screen.getByRole("button", { name: "booking:bookings.form.save" });
    await user.click(save);

    const alert = await screen.findByRole("alert");
    await waitFor(() => expect(alert).toHaveFocus());
    expect(alert).toMatchTextContent("booking:bookings.errors.buffer");
    expect(alert).toMatchTextContent("booking:bookings.errors.bufferSummary");
    expect(within(alert).getByRole("listitem")).toMatchTextContent("booking:time.labelWithPeriod");
    expect(save).toBeDisabled();
  });

  it.each(["network", "server"])(
    "reconciles a committed edit after a lost %s response without replacing the draft",
    async (failure) => {
      const user = userEvent.setup();
      let committed = false;
      let finishRead: (() => void) | undefined;
      const reading = new Promise<void>((resolve) => {
        finishRead = resolve;
      });
      const updated = {
        ...document,
        version: 8,
        start: "2026-10-19T09:00:00Z",
        end: "2026-10-19T11:00:00Z",
        purpose: "Server value",
      };
      server.use(
        http.get("/api/v2/bookings/41", async () => {
          if (committed) await reading;
          return HttpResponse.json(committed ? updated : document);
        }),
        http.get("/api/v2/booking-configurations", () =>
          HttpResponse.json(bookingConfigurationResponse(bookableItemFixtures[0])),
        ),
        http.patch("/api/v2/bookings/41", () => {
          committed = true;
          return failure === "network" ? HttpResponse.error() : HttpResponse.json({ status: 503 }, { status: 503 });
        }),
      );
      const { router, queryClient } = renderEdit();
      const purpose = await screen.findByDisplayValue("Cell imaging");
      await user.clear(purpose);
      await user.type(purpose, "Keep this draft");
      const start = within(screen.getByRole("group", { name: "booking:bookings.form.start" })).getByLabelText(
        "booking:bookings.form.time",
      );
      const originalTime = start.getAttribute("value");
      const save = screen.getByRole("button", { name: "booking:bookings.form.save" });
      await user.click(save);
      await waitFor(() => expect(committed).toBe(true));

      expect(save).toBeDisabled();
      expect(screen.queryByRole("alert")).not.toBeInTheDocument();
      expect(purpose).toHaveValue("Keep this draft");
      finishRead?.();

      expect(await screen.findByRole("alert")).toHaveTextContent("booking:bookings.errors.outcomeUncertain");
      expect(queryClient.getQueryData(bookingQueryOptions(41).queryKey)).toMatchObject({
        version: 8,
        start: Temporal.Instant.from(updated.start),
        end: Temporal.Instant.from(updated.end),
      });
      expect(purpose).toHaveValue("Keep this draft");
      expect(start).toHaveValue(originalTime);
      expect(router.state.location.pathname).toBe("/booking/calendar/bookings/41/edit");
    },
  );

  it.each([
    [true, document],
    [false, { ...document, canEdit: false }],
    [false, { ...document, state: "CANCELLED" }],
  ])("opens the edit route only for an editable booking (%s)", async (expected, booking) => {
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/bookings/41", () => HttpResponse.json(booking)),
    );
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    await expect(canOpenBookingEdit(queryClient, "41")).resolves.toBe(expected);
  });

  it("normalises a non-editable direct edit URL without rendering a form", async () => {
    server.use(http.get("/api/v2/bookings/41", () => HttpResponse.json({ ...document, canEdit: false })));
    const { router } = renderEdit();

    await waitFor(() => expect(router.state.location.pathname).toBe("/booking/calendar/bookings/41"));
    expect(await screen.findByRole("heading", { name: "booking:bookings.details.title" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "booking:bookings.form.save" })).not.toBeInTheDocument();
  });
});
