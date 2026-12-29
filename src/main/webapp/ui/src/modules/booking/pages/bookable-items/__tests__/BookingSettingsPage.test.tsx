import { QueryClient } from "@tanstack/react-query";
import { act, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { describe, expect, it } from "vitest";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import { getGetAdminBookingSettingsQueryKey } from "@/modules/common/api/v2/generated/booking-settings/booking-settings";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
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

  it("hides full-day time fields while preserving the 24:00 API value", async () => {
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

    const monday = await screen.findByRole("group", { name: "Monday" });
    expect(within(monday).queryByLabelText("booking:settings.fields.openingEnd")).not.toBeInTheDocument();
    expect(within(monday).getByRole("checkbox", { name: "booking:settings.openingHours.openAllDay" })).toBeChecked();

    await user.click(screen.getByRole("checkbox", { name: "booking:settings.fields.allowDoubleBooking" }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByRole("button", { name: "common:settingsPage.saved" })).toBeDisabled();
    expect(submitted).toMatchObject({ openingHours: fullDaySettings.openingHours });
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
    expect(body).toEqual({
      slotGranularityMinutes: 5,
      incrementUnit: "MINUTES",
      openingHours: settings.openingHours,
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

  it("keeps a stale form open and asks the admin to reload", async () => {
    const user = userEvent.setup();
    server.use(
      http.get("/api/v2/booking-settings/admin", () => HttpResponse.json(settings, { headers: { ETag: '"0"' } })),
      http.patch("/api/v2/booking-settings/admin", () =>
        HttpResponse.json<ApiV2Problem>(
          { title: "Request failed", status: 412, code: "errors.booking.configuration.stale", detail: "stale" },
          { status: 412 },
        ),
      ),
    );
    renderBookingSettingsPage();

    await user.click(
      await screen.findByRole("checkbox", {
        name: "booking:settings.fields.allowDoubleBooking",
      }),
    );
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    expect(await screen.findByText("booking:settings.errors.stale")).toBeVisible();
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
});
