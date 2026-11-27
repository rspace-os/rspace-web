import { QueryClient } from "@tanstack/react-query";
import { act, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import * as v from "valibot";
import { describe, expect, it } from "vitest";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import {
  DEFAULT_SCHEDULING_SETTINGS,
  SchedulingSettingsSchema,
} from "@/modules/booking/configuration/schedulingSettingsSchema";
import { validOpeningHours } from "@/modules/booking/domain/bookingOpeningHours";
import { getGetAdminBookingSettingsQueryKey } from "@/modules/common/api/v2/generated/booking-settings/booking-settings";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type { BookingAdminSettingsDocument } from "@/modules/common/api/v2/generated/models/bookingAdminSettingsDocument";
import { bookingSettingsFixture, renderBookingSettingsPage } from "./bookingSettingsTestHarness";

const settings = { ...bookingSettingsFixture, state: "ACTIVE" as const };

describe("BookingSettingsPage", () => {
  it.each([
    ["H12", "twelveHour", "H24", "twentyFourHour"],
    ["H24", "twentyFourHour", "H12", "twelveHour"],
  ] as const)(
    "keeps persisted %s, the saved choice, and Automatic distinct",
    async (initial, initialLabel, next, nextLabel) => {
      const user = userEvent.setup();
      const bodies: unknown[] = [];
      let current = { ...settings, timeFormat: initial };
      server.use(
        oauthTokenHandler(),
        http.get("/api/v2/booking-settings/admin", () =>
          HttpResponse.json(current, { headers: { ETag: `"${current.configurationVersion}"` } }),
        ),
        http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
          const body = (await request.json()) as Record<string, unknown>;
          expect(request.headers.get("If-Match")).toBe(`"${current.configurationVersion}"`);
          expect(body).not.toHaveProperty("configurationVersion");
          bodies.push(body);
          current = { ...current, ...body, configurationVersion: current.configurationVersion + 1 };
          return HttpResponse.json(current, { headers: { ETag: `"${current.configurationVersion}"` } });
        }),
      );
      renderBookingSettingsPage();

      expect(
        await screen.findByRole("radio", { name: `booking:preferences.timeFormat.${initialLabel}` }),
      ).toBeChecked();
      expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
      await user.click(screen.getByRole("radio", { name: `booking:preferences.timeFormat.${nextLabel}` }));
      await user.click(screen.getByRole("button", { name: "common:actions.save" }));

      expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
      expect(screen.getByRole("status")).toHaveTextContent("common:settingsPage.saved");
      expect(bodies[0]).toMatchObject({ timeFormat: next });
      expect(screen.getByRole("radio", { name: `booking:preferences.timeFormat.${nextLabel}` })).toBeChecked();

      await user.click(screen.getByRole("radio", { name: "booking:preferences.timeFormat.automatic" }));
      expect(screen.getByRole("radio", { name: "booking:preferences.timeFormat.automatic" })).toBeChecked();
      expect(screen.queryByText("common:settingsPage.saved")).not.toBeInTheDocument();
      expect(screen.getByRole("button", { name: "common:actions.save" })).toBeEnabled();
      await user.click(screen.getByRole("button", { name: "common:actions.save" }));

      expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
      expect(screen.getByRole("status")).toHaveTextContent("common:settingsPage.saved");
      expect(bodies[1]).toMatchObject({ timeFormat: "AUTOMATIC" });
      expect(screen.getByRole("radio", { name: "booking:preferences.timeFormat.automatic" })).toBeChecked();
    },
  );

  it("keeps the draft's ETag after a background settings refresh", async () => {
    const user = userEvent.setup();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    let current = settings;
    let submitted: unknown;
    server.use(
      http.get("/api/v2/booking-settings/admin", () =>
        HttpResponse.json(current, { headers: { ETag: `"${current.configurationVersion}"` } }),
      ),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        expect(request.headers.get("If-Match")).toBe('"0"');
        submitted = await request.json();
        return HttpResponse.json<ApiV2Problem>(
          { title: "Request failed", status: 412, code: "errors.booking.configuration.stale" },
          { status: 412 },
        );
      }),
    );
    renderBookingSettingsPage(queryClient);
    const doubleBooking = await screen.findByRole("checkbox", {
      name: "booking:settings.fields.allowDoubleBooking",
    });
    await user.click(doubleBooking);
    current = {
      ...settings,
      configurationVersion: 1,
      openingHours: settings.openingHours.map((entry) => ({ ...entry, end: "20:00" })),
    };
    await act(() => queryClient.refetchQueries({ queryKey: getGetAdminBookingSettingsQueryKey() }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByText("booking:settings.errors.stale")).toBeVisible();
    expect(submitted).toMatchObject({
      openingHours: settings.openingHours,
      allowDoubleBooking: true,
    });
    expect(doubleBooking).toBeChecked();
  });

  it("refreshes a clean form and uses the refreshed version on its next save", async () => {
    const user = userEvent.setup();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    let current = settings;
    let submitted: unknown;
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-settings/admin", () =>
        HttpResponse.json(current, { headers: { ETag: `"${current.configurationVersion}"` } }),
      ),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        expect(request.headers.get("If-Match")).toBe('"1"');
        submitted = await request.json();
        expect(submitted).not.toHaveProperty("configurationVersion");
        return HttpResponse.json(
          { ...current, allowDoubleBooking: true, configurationVersion: 2 },
          { headers: { ETag: '"2"' } },
        );
      }),
    );
    renderBookingSettingsPage(queryClient);
    await screen.findByRole("group", { name: "Monday" });
    current = {
      ...settings,
      configurationVersion: 1,
      openingHours: settings.openingHours.map((entry) => ({ ...entry, end: "20:00" })),
    };
    await act(() => queryClient.refetchQueries({ queryKey: getGetAdminBookingSettingsQueryKey() }));
    await waitFor(() =>
      expect(
        within(screen.getByRole("group", { name: "Monday" })).getByLabelText("booking:settings.fields.openingEnd"),
      ).toHaveValue("20:00"),
    );
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
    await user.click(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));
    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(submitted).toMatchObject({
      openingHours: current.openingHours,
      allowDoubleBooking: true,
    });
  });

  it("explicitly discards a conflicted draft and reloads the latest settings", async () => {
    const user = userEvent.setup();
    let current = settings;
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-settings/admin", () =>
        HttpResponse.json(current, { headers: { ETag: `"${current.configurationVersion}"` } }),
      ),
      http.patch("/api/v2/booking-settings/admin", ({ request }) => {
        expect(request.headers.get("If-Match")).toBe('"0"');
        return HttpResponse.json<ApiV2Problem>(
          { title: "Request failed", status: 412, code: "errors.booking.configuration.stale" },
          { status: 412 },
        );
      }),
    );
    renderBookingSettingsPage();
    await user.click(await screen.findByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" }));
    const closes = within(screen.getByRole("group", { name: "Monday" })).getByLabelText(
      "booking:settings.fields.openingEnd",
    );
    await user.clear(closes);
    await user.type(closes, "12:00");
    current = {
      ...settings,
      configurationVersion: 1,
      openingHours: settings.openingHours.map((entry) => ({ ...entry, end: "20:00" })),
    };
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));
    await screen.findByRole("button", { name: "booking:settings.actions.reload" });
    await user.click(screen.getByRole("button", { name: "booking:settings.actions.reload" }));
    await waitFor(() =>
      expect(
        within(screen.getByRole("group", { name: "Monday" })).getByLabelText("booking:settings.fields.openingEnd"),
      ).toHaveValue("20:00"),
    );
    expect(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" })).not.toBeChecked();
    expect(screen.queryByText("booking:settings.errors.stale")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
  });

  it("locks editing and saving while explicitly reloading a conflicted draft", async () => {
    const user = userEvent.setup();
    let release!: () => void;
    const responseReady = new Promise<void>((resolve) => {
      release = resolve;
    });
    let loads = 0;
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-settings/admin", async () => {
        loads += 1;
        if (loads > 1) await responseReady;
        return HttpResponse.json(
          { ...settings, configurationVersion: loads - 1 },
          { headers: { ETag: `"${loads - 1}"` } },
        );
      }),
      http.patch("/api/v2/booking-settings/admin", ({ request }) => {
        expect(request.headers.get("If-Match")).toBe('"0"');
        return HttpResponse.json<ApiV2Problem>(
          { title: "Request failed", status: 412, code: "errors.booking.configuration.stale" },
          { status: 412 },
        );
      }),
    );
    renderBookingSettingsPage();
    const doubleBooking = await screen.findByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" });
    await user.click(doubleBooking);
    const save = screen.getByRole("button", { name: "common:actions.save" });
    await user.click(save);
    await user.click(await screen.findByRole("button", { name: "booking:settings.actions.reload" }));
    expect(doubleBooking).toHaveAttribute("aria-disabled", "true");
    expect(save).toBeDisabled();
    expect(screen.getByRole("radio", { name: "booking:preferences.timeFormat.twentyFourHour" })).toBeDisabled();
    await act(async () => {
      release();
      await responseReady;
    });
    await waitFor(() =>
      expect(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" })).not.toHaveAttribute(
        "aria-disabled",
        "true",
      ),
    );
    expect(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" })).not.toBeChecked();
  });

  it("allows closing at 24:00 after any valid start", () => {
    expect(validOpeningHours("00:00", "24:00")).toBe(true);
    expect(validOpeningHours("08:00", "24:00")).toBe(true);
    expect(validOpeningHours("24:00", "24:00")).toBe(false);
  });

  it("defaults to every weekday open for the full day", () => {
    expect(DEFAULT_SCHEDULING_SETTINGS).toMatchObject({
      openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
    });
    expect(v.safeParse(SchedulingSettingsSchema, DEFAULT_SCHEDULING_SETTINGS).success).toBe(true);
  });

  it.each([
    ["no open days", [], "openingHours"],
    ["duplicate weekdays", [1, 1].map((dayOfWeek) => ({ dayOfWeek, start: "09:00", end: "17:00" })), "openingHours"],
    ["an out-of-range weekday", [{ dayOfWeek: 8, start: "09:00", end: "17:00" }], "openingHours.0.dayOfWeek"],
    ["a reversed interval", [{ dayOfWeek: 2, start: "16:00", end: "10:00" }], "openingHours.0.end"],
  ])("rejects scheduling settings with %s", (_, openingHours, path) => {
    const result = v.safeParse(SchedulingSettingsSchema, { ...DEFAULT_SCHEDULING_SETTINGS, openingHours });
    expect(result.success).toBe(false);
    expect(result.issues?.map((issue) => v.getDotPath(issue))).toEqual([path]);
  });

  it("accepts 24:00 after a non-midnight start", () => {
    const result = v.safeParse(SchedulingSettingsSchema, {
      ...DEFAULT_SCHEDULING_SETTINGS,
      openingHours: [{ dayOfWeek: 2, start: "08:00", end: "24:00" }],
    });
    expect(result.success).toBe(true);
  });

  it("submits only the supplied open weekdays", () => {
    const output = v.parse(SchedulingSettingsSchema, {
      ...DEFAULT_SCHEDULING_SETTINGS,
      openingHours: [{ dayOfWeek: 1, start: "00:00", end: "24:00" }],
    });
    expect(output.openingHours).toEqual([{ dayOfWeek: 1, start: "00:00", end: "24:00" }]);
  });

  it("shows full-day closing as 00:00 while preserving the 24:00 API value", async () => {
    const user = userEvent.setup();
    let submitted: Record<string, unknown> | undefined;
    const fullDaySettings = {
      ...settings,
      openingHours: settings.openingHours.map((entry) => ({ ...entry, start: "00:00", end: "24:00" })),
    };
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-settings/admin", () =>
        HttpResponse.json(fullDaySettings, { headers: { ETag: '"0"' } }),
      ),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        expect(request.headers.get("If-Match")).toBe('"0"');
        submitted = (await request.json()) as Record<string, unknown>;
        expect(submitted).not.toHaveProperty("configurationVersion");
        return HttpResponse.json(fullDaySettings, { headers: { ETag: '"0"' } });
      }),
    );
    renderBookingSettingsPage();

    const openingEnd = within(await screen.findByRole("group", { name: "Monday" })).getByLabelText(
      "booking:settings.fields.openingEnd",
    );
    expect(openingEnd).toHaveValue("00:00");
    expect(
      within(screen.getByRole("group", { name: "Monday" })).getByRole("checkbox", {
        name: "booking:settings.openingHours.openAllDay",
      }),
    ).toBeChecked();

    await user.click(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(submitted).toMatchObject({
      openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
    });
  });

  it("does not submit an invalid maximum duration", async () => {
    const user = userEvent.setup();
    let patches = 0;
    server.use(
      http.get("/api/v2/booking-settings/admin", () => HttpResponse.json(settings, { headers: { ETag: '"0"' } })),
      http.patch("/api/v2/booking-settings/admin", () => {
        patches += 1;
        return HttpResponse.json(settings, { headers: { ETag: '"0"' } });
      }),
    );
    renderBookingSettingsPage();

    const maximum = await screen.findByRole("spinbutton", {
      name: "booking:settings.fields.maximumDuration",
    });
    await user.clear(maximum);
    await user.type(maximum, "7");
    expect(maximum).toHaveAccessibleDescription(
      "booking:settings.fields.maximumDurationDescription booking:settings.errors.maximumDuration",
    );
    expect(screen.getByText("booking:settings.errors.maximumDuration")).toBeVisible();
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(patches).toBe(0);
  });

  it("preserves asymmetric buffers during an unrelated edit", async () => {
    const user = userEvent.setup();
    let body: unknown;
    server.use(
      http.get("/api/v2/booking-settings/admin", () => HttpResponse.json(settings, { headers: { ETag: '"0"' } })),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        if (!request.headers.has("If-Match")) return new HttpResponse(null, { status: 428 });
        expect(request.headers.get("If-Match")).toBe('"0"');
        body = await request.json();
        return HttpResponse.json(
          { ...settings, allowDoubleBooking: true, configurationVersion: 1 },
          { headers: { ETag: '"1"' } },
        );
      }),
    );
    renderBookingSettingsPage();

    const buffer = await screen.findByRole("spinbutton", {
      name: "booking:settings.fields.bufferBefore",
    });
    expect(buffer).toHaveValue(3);
    expect(buffer).toBeRequired();
    expect(screen.getByRole("spinbutton", { name: "booking:settings.fields.bufferAfter" })).toHaveValue(7);
    await user.click(
      screen.getByRole("checkbox", {
        name: "booking:settings.fields.allowDoubleBooking",
      }),
    );
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    const savedButton = await screen.findByRole("button", { name: "common:settingsPage.saved" });
    expect(savedButton).toBeDisabled();
    expect(screen.getByRole("status")).toHaveTextContent("common:settingsPage.saved");
    expect(body).toEqual({
      slotGranularityMinutes: 5,
      incrementUnit: "MINUTES",
      openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "08:00", end: "18:00" })),
      bufferBeforeMinutes: 3,
      bufferAfterMinutes: 7,
      maxBookingDurationMinutes: 0,
      allowDoubleBooking: true,
      availabilityWindowStart: "08:00",
      availabilityWindowEnd: "18:00",
      timezoneMode: "BROWSER",
      customTimezone: null,
      timeFormat: "AUTOMATIC",
    });

    await user.click(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" }));
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeEnabled();
    expect(screen.queryByRole("button", { name: "common:settingsPage.saved" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" }));
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
  });

  it("edits the before gap independently of the after gap", async () => {
    const user = userEvent.setup();
    let body: Record<string, unknown> | undefined;
    server.use(
      http.get("/api/v2/booking-settings/admin", () => HttpResponse.json(settings, { headers: { ETag: '"0"' } })),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        expect(request.headers.get("If-Match")).toBe('"0"');
        expect(body).not.toHaveProperty("configurationVersion");
        return HttpResponse.json({ ...settings, ...body, configurationVersion: 1 }, { headers: { ETag: '"1"' } });
      }),
    );
    renderBookingSettingsPage();

    const buffer = await screen.findByRole("spinbutton", {
      name: "booking:settings.fields.bufferBefore",
    });
    await user.clear(buffer);
    await user.type(buffer, "12");
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(body).toMatchObject({
      bufferBeforeMinutes: 12,
      bufferAfterMinutes: 7,
    });
    expect(body).not.toHaveProperty("configurationVersion");

    await user.click(screen.getByRole("radio", { name: "booking:preferences.timezone.institution" }));
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeEnabled();
  });

  it("saves the institution default Time format with the display defaults", async () => {
    const user = userEvent.setup();
    let body: Record<string, unknown> | undefined;
    let current = { ...settings, timeFormat: "H12" as const };
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-settings/admin", () =>
        HttpResponse.json<BookingAdminSettingsDocument>(current, {
          headers: { ETag: `"${current.configurationVersion}"` },
        }),
      ),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        expect(request.headers.get("If-Match")).toBe('"0"');
        expect(body).not.toHaveProperty("configurationVersion");
        current = { ...current, ...body, configurationVersion: current.configurationVersion + 1 };
        return HttpResponse.json<BookingAdminSettingsDocument>(current, {
          headers: { ETag: `"${current.configurationVersion}"` },
        });
      }),
    );
    renderBookingSettingsPage();

    expect(await screen.findByRole("radio", { name: "booking:preferences.timeFormat.twelveHour" })).toBeChecked();
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
    await user.click(screen.getByRole("radio", { name: "booking:preferences.timeFormat.twentyFourHour" }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(body).toMatchObject({ timeFormat: "H24", timezoneMode: "BROWSER" });
    expect(screen.getByRole("radio", { name: "booking:preferences.timeFormat.twentyFourHour" })).toBeChecked();
  });

  it.each([412, 503])("keeps the weekday draft available after a failed save (%s)", async (status) => {
    const user = userEvent.setup();
    server.use(
      http.get("/api/v2/booking-settings/admin", () => HttpResponse.json(settings, { headers: { ETag: '"0"' } })),
      http.patch("/api/v2/booking-settings/admin", ({ request }) => {
        expect(request.headers.get("If-Match")).toBe('"0"');
        return HttpResponse.json(
          {
            status,
            ...(status === 412 ? { code: "errors.booking.configuration.stale" } : {}),
          },
          { status },
        );
      }),
    );
    renderBookingSettingsPage();

    await user.click(
      await screen.findByRole("checkbox", {
        name: "booking:settings.fields.allowDoubleBooking",
      }),
    );
    const closes = within(screen.getByRole("group", { name: "Monday" })).getByLabelText(
      "booking:settings.fields.openingEnd",
    );
    await user.clear(closes);
    await user.type(closes, "12:00");
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(
      await screen.findByText(status === 412 ? "booking:settings.errors.stale" : "booking:settings.errors.save"),
    ).toBeVisible();
    expect(
      within(screen.getByRole("group", { name: "Monday" })).getByLabelText("booking:settings.fields.openingEnd"),
    ).toHaveValue("12:00");
    expect(screen.getByRole("button", { name: "common:actions.save" })).toBeEnabled();
  });

  it("keeps the saved values and their version when settings cannot be read again", async () => {
    const user = userEvent.setup();
    const ifMatch: (string | null)[] = [];
    server.use(
      http.get("/api/v2/booking-settings/admin", () =>
        ifMatch.length > 0
          ? new HttpResponse(null, { status: 503 })
          : HttpResponse.json(bookingSettingsFixture, { headers: { ETag: '"0"' } }),
      ),
      http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
        ifMatch.push(request.headers.get("If-Match"));
        const body = (await request.json()) as object;
        return HttpResponse.json(
          { ...bookingSettingsFixture, ...body, configurationVersion: ifMatch.length },
          { headers: { ETag: `"${ifMatch.length}"` } },
        );
      }),
    );
    renderBookingSettingsPage();
    const doubleBooking = await screen.findByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" });
    await user.click(doubleBooking);
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));
    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    // Saving remounts the fields.
    const saved = screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" });
    expect(saved).toBeChecked();

    await user.click(saved);
    await user.click(await screen.findByRole("button", { name: "common:actions.save" }));
    await waitFor(() => expect(ifMatch).toEqual(['"0"', '"1"']));
  });

  describe("weekly opening hours", () => {
    function serve(initial: typeof settings = settings) {
      const submitted: Record<string, unknown>[] = [];
      let current = initial;
      server.use(
        oauthTokenHandler(),
        http.get("/api/v2/booking-settings/admin", () =>
          HttpResponse.json<BookingAdminSettingsDocument>(current, {
            headers: { ETag: `"${current.configurationVersion}"` },
          }),
        ),
        http.patch("/api/v2/booking-settings/admin", async ({ request }) => {
          const body = (await request.json()) as Record<string, unknown>;
          expect(body).not.toHaveProperty("configurationVersion");
          expect(request.headers.get("If-Match")).toBe(`"${current.configurationVersion}"`);
          submitted.push(body);
          current = { ...current, ...body, configurationVersion: current.configurationVersion + 1 };
          return HttpResponse.json<BookingAdminSettingsDocument>(current, {
            headers: { ETag: `"${current.configurationVersion}"` },
          });
        }),
      );
      return submitted;
    }
    const dayHours = (day: string) => screen.getByRole("group", { name: day });
    const save = () => screen.getByRole("button", { name: "common:actions.save" });

    it("shows seven independent rows and saves one-day edits immediately", async () => {
      const user = userEvent.setup();
      const submitted = serve();
      renderBookingSettingsPage();
      await screen.findByRole("group", { name: "Monday" });
      const list = screen.getByRole("list", { name: "booking:bookableItemDetails.fields.openingHours" });
      expect(within(list).getAllByRole("listitem")).toHaveLength(7);
      const mondayEnd = within(dayHours("Monday")).getByLabelText("booking:settings.fields.openingEnd");
      await user.clear(mondayEnd);
      await user.type(mondayEnd, "16:00");
      expect(within(dayHours("Tuesday")).getByLabelText("booking:settings.fields.openingEnd")).toHaveValue("18:00");
      await user.click(save());
      await screen.findByRole("button", { name: "common:settingsPage.saved" });
      expect(submitted[0]).toMatchObject({
        openingHours: settings.openingHours.map((entry) =>
          entry.dayOfWeek === 1 ? { ...entry, end: "16:00" } : entry,
        ),
      });
    });

    it("retains a closed day's unsaved hours and starts a newly enabled day all day", async () => {
      const user = userEvent.setup();
      serve({ ...settings, openingHours: settings.openingHours.filter((entry) => entry.dayOfWeek !== 7) });
      renderBookingSettingsPage();
      await screen.findByRole("group", { name: "Monday" });
      const start = within(dayHours("Tuesday")).getByLabelText("booking:settings.fields.openingStart");
      await user.clear(start);
      await user.type(start, "10:00");
      await user.click(screen.getByRole("checkbox", { name: "Tuesday" }));
      expect(screen.queryByRole("group", { name: "Tuesday" })).not.toBeInTheDocument();
      await user.click(screen.getByRole("checkbox", { name: "Tuesday" }));
      expect(within(dayHours("Tuesday")).getByLabelText("booking:settings.fields.openingStart")).toHaveValue("10:00");
      await user.click(screen.getByRole("checkbox", { name: "Sunday" }));
      expect(
        within(dayHours("Sunday")).getByRole("checkbox", { name: "booking:settings.openingHours.openAllDay" }),
      ).toBeChecked();
    });

    it("submits closed days by omission and rejects an empty week", async () => {
      const user = userEvent.setup();
      const submitted = serve();
      renderBookingSettingsPage();
      await screen.findByRole("group", { name: "Monday" });
      for (const day of ["Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"]) {
        await user.click(screen.getByRole("checkbox", { name: day }));
      }
      await user.click(save());
      await screen.findByRole("button", { name: "common:settingsPage.saved" });
      expect(submitted[0]).toMatchObject({ openingHours: [settings.openingHours[0]] });
      await user.click(screen.getByRole("checkbox", { name: "Monday" }));
      expect(screen.getByText("booking:settings.openingHours.errors.noDays")).toBeVisible();
      expect(screen.getByRole("checkbox", { name: "Monday" })).toHaveAccessibleDescription(
        "booking:settings.openingHours.errors.noDays",
      );
      await user.click(save());
      expect(submitted).toHaveLength(1);
    });
  });
});
