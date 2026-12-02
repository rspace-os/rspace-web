import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import {
  createBookingSettingsFixture,
  renderBookingSettingsPage,
  serveBookingSettings,
} from "./bookingSettingsTestHarness";

const settings = createBookingSettingsFixture({
  slotGranularityMinutes: 15,
  openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
  bufferBeforeMinutes: 0,
  bufferAfterMinutes: 0,
});

function serve(initial: Partial<typeof settings> = {}) {
  return serveBookingSettings({ ...settings, ...initial });
}

const increment = () => screen.getByRole("spinbutton", { name: "booking:settings.fields.granularity" });
const unit = (name: "Minutes" | "Hours" | "Days") =>
  within(screen.getByRole("group", { name: "booking:settings.fields.incrementUnit" })).getByRole("button", {
    name: `booking:settings.fields.increment${name}`,
  });
const maximum = () => screen.getByRole("spinbutton", { name: "booking:settings.fields.maximumDuration" });
const save = () => screen.getByRole("button", { name: "booking:settings.actions.save" });
const openDay = (day: string) =>
  screen.getByRole("checkbox", {
    name: day,
  });
const sharedOpenAllDay = () =>
  within(screen.getByRole("group", { name: "Monday" })).getByRole("checkbox", {
    name: "booking:settings.openingHours.openAllDay",
  });

async function setNumber(user: ReturnType<typeof userEvent.setup>, input: HTMLElement, value: string) {
  await user.clear(input);
  await user.type(input, value);
}

describe("Booking settings time increment", () => {
  it("accepts a 60-minute increment in 09:15-10:15", async () => {
    const user = userEvent.setup();
    const submitted = serve({
      openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "09:15", end: "10:15" })),
    });
    renderBookingSettingsPage();

    await setNumber(user, await screen.findByRole("spinbutton", { name: "booking:settings.fields.granularity" }), "60");
    await user.click(save());
    await screen.findByRole("button", { name: "booking:preferences.actions.saved" });
    expect(submitted[0]).toMatchObject({
      slotGranularityMinutes: 60,
      incrementUnit: "MINUTES",
    });
  });

  it("offers Days only while every weekday is open all day", async () => {
    const user = userEvent.setup();
    serve({
      openingHours: [1, 2, 3, 4, 5, 6, 7]
        .map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" }))
        .map(
          (entry) =>
            [{ dayOfWeek: 3, start: "00:00", end: "24:00" }].find((day) => day.dayOfWeek === entry.dayOfWeek) ?? entry,
        ),
    });
    const { container } = renderBookingSettingsPage();

    // A redundant full-day exception still leaves every day open all day.
    await screen.findByRole("spinbutton", { name: "booking:settings.fields.granularity" });
    expect(unit("Days")).not.toHaveAttribute("aria-disabled");

    await user.click(openDay("Sunday"));
    expect(unit("Days")).toHaveAttribute("aria-disabled", "true");
    expect(unit("Days")).toHaveAccessibleDescription("booking:settings.fields.incrementDaysUnavailable");
    // It stays focusable so its reason can be read, but does not change the unit.
    unit("Days").focus();
    expect(unit("Days")).toHaveFocus();
    await user.click(unit("Days"));
    expect(unit("Minutes")).toHaveAttribute("aria-pressed", "true");
    await expectAccessible(container);

    await user.click(openDay("Sunday"));
    expect(unit("Days")).not.toHaveAttribute("aria-disabled");
    await user.click(sharedOpenAllDay());
    expect(unit("Days")).toHaveAttribute("aria-disabled", "true");
  });

  it("keeps Days selected but blocks saving once a weekday closes or the hours narrow", async () => {
    const user = userEvent.setup();
    const submitted = serve();
    renderBookingSettingsPage();

    await user.click(
      within(await screen.findByRole("group", { name: "booking:settings.fields.incrementUnit" })).getByRole("button", {
        name: "booking:settings.fields.incrementDays",
      }),
    );
    await setNumber(user, increment(), "1");
    expect(screen.queryByText("booking:settings.errors.incrementDaysNeedFullWeek")).not.toBeInTheDocument();

    await user.click(openDay("Sunday"));
    expect(screen.getByText("booking:settings.errors.incrementDaysNeedFullWeek")).toBeVisible();
    expect(unit("Days")).toHaveAttribute("aria-pressed", "true");
    await user.click(save());
    expect(submitted).toHaveLength(0);

    await user.click(openDay("Sunday"));
    expect(screen.queryByText("booking:settings.errors.incrementDaysNeedFullWeek")).not.toBeInTheDocument();
    await user.click(sharedOpenAllDay());
    expect(screen.getByText("booking:settings.errors.incrementDaysNeedFullWeek")).toBeVisible();
    await user.click(save());
    expect(submitted).toHaveLength(0);

    await user.click(unit("Hours"));
    expect(screen.queryByText("booking:settings.errors.incrementDaysNeedFullWeek")).not.toBeInTheDocument();
    await user.click(save());
    await screen.findByRole("button", { name: "booking:preferences.actions.saved" });
    expect(submitted[0]).toMatchObject({
      slotGranularityMinutes: 60,
      incrementUnit: "HOURS",
      openingHours: settings.openingHours.map((entry) =>
        entry.dayOfWeek === 1 ? { ...entry, start: "09:00", end: "17:00" } : entry,
      ),
    });
  });

  it("enforces the nominal Days maximum without a multiple-of-increment rule", async () => {
    const user = userEvent.setup();
    const submitted = serve();
    renderBookingSettingsPage();

    await user.click(
      within(await screen.findByRole("group", { name: "booking:settings.fields.incrementUnit" })).getByRole("button", {
        name: "booking:settings.fields.incrementDays",
      }),
    );
    await setNumber(user, increment(), "1");
    await setNumber(user, maximum(), "1380");
    expect(maximum()).toHaveAccessibleDescription(
      "booking:settings.fields.maximumDurationDescription booking:settings.errors.maximumDurationDays",
    );
    await setNumber(user, maximum(), "1440");
    expect(screen.queryByText("booking:settings.errors.maximumDurationDays")).not.toBeInTheDocument();
    await setNumber(user, maximum(), "1500");
    expect(screen.queryByText("booking:settings.errors.maximumDurationDays")).not.toBeInTheDocument();

    await user.click(save());
    await screen.findByRole("button", { name: "booking:preferences.actions.saved" });
    expect(submitted[0]).toMatchObject({
      slotGranularityMinutes: 1440,
      incrementUnit: "DAYS",
      maxBookingDurationMinutes: 1500,
    });
  });

  it.each([
    ["MINUTES", 15, "600000", "maximumDurationAboveLimit"],
    ["MINUTES", 15, "10", "maximumDurationBelowIncrement"],
    ["MINUTES", 15, "20", "maximumDurationMultiple"],
    ["HOURS", 120, "10000", "maximumDurationAboveLimit"],
    ["HOURS", 120, "1.5", "maximumDurationBelowIncrement"],
    ["HOURS", 120, "2.5", "maximumDurationMultiple"],
    ["DAYS", 1440, "400", "maximumDurationAboveLimit"],
    ["DAYS", 1440, "0.5", "maximumDurationDays"],
  ] as const)(
    "names the broken maximum rule for a %s increment of %i minutes and a maximum of %s in that unit",
    async (incrementUnit, minutes, typed, key) => {
      const user = userEvent.setup();
      serve({ slotGranularityMinutes: minutes, incrementUnit });
      renderBookingSettingsPage();

      await setNumber(
        user,
        await screen.findByRole("spinbutton", { name: "booking:settings.fields.maximumDuration" }),
        typed,
      );
      expect(maximum()).toHaveAccessibleDescription(
        `booking:settings.fields.maximumDurationDescription booking:settings.errors.${key}`,
      );
    },
  );

  it("revalidates an untouched maximum when the unit or quantity changes", async () => {
    const user = userEvent.setup();
    const submitted = serve({ maxBookingDurationMinutes: 90 });
    renderBookingSettingsPage();

    await screen.findByRole("spinbutton", { name: "booking:settings.fields.granularity" });
    expect(screen.queryByText("booking:settings.errors.maximumDurationBelowIncrement")).not.toBeInTheDocument();
    await user.click(unit("Hours"));
    expect(increment()).toHaveValue(15);
    expect(screen.getByText("booking:settings.errors.maximumDurationBelowIncrement")).toBeVisible();
    await setNumber(user, increment(), "1.5");
    expect(screen.queryByText("booking:settings.errors.maximumDurationBelowIncrement")).not.toBeInTheDocument();

    // 1.5 Hours becomes 1.5 Days: shown invalid, never rounded.
    await user.click(unit("Days"));
    expect(increment()).toHaveValue(1.5);
    expect(maximum()).toHaveValue(90);
    expect(screen.getByText("booking:settings.errors.incrementWholeDays")).toBeVisible();
    expect(screen.getByText("booking:settings.errors.maximumDurationDays")).toBeVisible();
    await user.click(save());
    expect(submitted).toHaveLength(0);
  });

  it.each([
    [1440, "HOURS", 24, "Hours"],
    [1440, "DAYS", 1, "Days"],
    [120, "MINUTES", 120, "Minutes"],
  ] as const)("shows a stored %i %s increment as %i %s", async (minutes, storedUnit, shown, pressed) => {
    serve({ slotGranularityMinutes: minutes, incrementUnit: storedUnit });
    renderBookingSettingsPage();

    expect(await screen.findByRole("spinbutton", { name: "booking:settings.fields.granularity" })).toHaveValue(shown);
    expect(unit(pressed)).toHaveAttribute("aria-pressed", "true");
  });

  it("keeps the saved unit when the saved settings become the new baseline", async () => {
    const user = userEvent.setup();
    const submitted = serve({ slotGranularityMinutes: 1440, incrementUnit: "HOURS" });
    renderBookingSettingsPage();

    await user.click(
      within(await screen.findByRole("group", { name: "booking:settings.fields.incrementUnit" })).getByRole("button", {
        name: "booking:settings.fields.incrementDays",
      }),
    );
    await setNumber(user, increment(), "1");
    await user.click(save());
    await screen.findByRole("button", { name: "booking:preferences.actions.saved" });
    expect(submitted[0]).toMatchObject({ slotGranularityMinutes: 1440, incrementUnit: "DAYS" });
    await waitFor(() => expect(unit("Days")).toHaveAttribute("aria-pressed", "true"));
    expect(increment()).toHaveValue(1);
  });
});

describe("Maximum duration units", () => {
  const maximumUnit = (name: "Minutes" | "Hours" | "Days") =>
    within(screen.getByRole("group", { name: "booking:settings.fields.maximumDurationUnit" })).getByRole("button", {
      name: `booking:settings.fields.increment${name}`,
    });
  it.each([
    ["Hours", "2", 120],
    ["Hours", "1.5", 90],
    ["Days", "3", 4320],
    ["Days", "0", 0],
  ] as const)("submits %s %s as %i elapsed minutes", async (unitName, quantity, expected) => {
    const user = userEvent.setup();
    const submitted = serve({ maxBookingDurationMinutes: 15 });
    renderBookingSettingsPage();
    await screen.findByRole("spinbutton", { name: "booking:settings.fields.maximumDuration" });
    await user.click(maximumUnit(unitName));
    await setNumber(user, maximum(), quantity);
    await user.click(save());
    await screen.findByRole("button", { name: "booking:preferences.actions.saved" });
    expect(submitted[0]).toMatchObject({ maxBookingDurationMinutes: expected });
  });
  it("keeps the quantity when switching units and blocks an invalid multiple", async () => {
    const user = userEvent.setup();
    const submitted = serve({ maxBookingDurationMinutes: 60 });
    renderBookingSettingsPage();
    await screen.findByRole("spinbutton", { name: "booking:settings.fields.maximumDuration" });
    expect(maximum()).toHaveValue(1);
    expect(maximumUnit("Hours")).toHaveAttribute("aria-pressed", "true");
    await user.click(maximumUnit("Minutes"));
    expect(maximum()).toHaveValue(1);
    await user.click(save());
    expect(submitted).toHaveLength(0);
    await user.click(maximumUnit("Days"));
    expect(maximum()).toHaveValue(1);
    await user.click(save());
    await screen.findByRole("button", { name: "booking:preferences.actions.saved" });
    expect(submitted[0]).toMatchObject({ maxBookingDurationMinutes: 1440 });
  });
});
