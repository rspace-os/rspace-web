import "@/modules/common/styles/index.css";
import { useForm } from "@formisch/react";
import { cleanup, render } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";
import { page, server, userEvent } from "vitest/browser";
import { BookingTimeFormatProvider } from "@/modules/booking/domain/bookingDisplayPreferences";
import type { OpeningHoursEntry } from "@/modules/booking/domain/bookingOpeningHours";
import { OpeningHoursEditor } from "./OpeningHoursEditor";
import { SchedulingSettingsSchema } from "./schedulingSettingsSchema";

function Editor({
  openingHours = [{ dayOfWeek: 1, start: "01:00", end: "24:00" }],
}: {
  openingHours?: OpeningHoursEntry[];
}) {
  const form = useForm({
    schema: SchedulingSettingsSchema,
    initialInput: {
      slotGranularityMinutes: 15,
      incrementUnit: "MINUTES",
      openingHours,
      bufferBeforeMinutes: 0,
      bufferAfterMinutes: 0,
      maxBookingDurationMinutes: 0,
      allowDoubleBooking: false,
    },
  });
  return <OpeningHoursEditor form={form} disabled={false} layout="stacked" />;
}

afterEach(cleanup);

test.each(["H12", "H24"] as const)("keeps midnight segment edits mounted with %s formatting", async (timeFormat) => {
  render(
    <BookingTimeFormatProvider timeFormat={timeFormat}>
      <Editor />
    </BookingTimeFormatProvider>,
  );
  const start = page.getByLabelText("Opening start");
  const allDay = page.getByRole("checkbox", { name: "Open all day" });
  // Tab reaches the first native time segment without relying on engine-specific pointer hit areas.
  await page.getByRole("checkbox", { name: "Monday", exact: true }).click();
  await page.getByRole("checkbox", { name: "Monday", exact: true }).click();
  await userEvent.tab();
  await expect.element(start).toHaveFocus();
  // Linux WebKit has no native time segments; use its complete-value editor.
  const segmented = server.browser !== "webkit" || CSS.supports("font", "-apple-system-body");
  if (segmented) await userEvent.keyboard("00");
  else await start.fill("00:00");
  await expect.element(allDay).toBeChecked();
  await expect.element(start).toHaveFocus();
  await expect.element(start).toBeEnabled();
  if (segmented) await userEvent.keyboard("30");
  else await start.fill("00:30");
  await expect.element(start).toHaveValue("00:30");
  await expect.element(allDay).not.toBeChecked();
  await allDay.click();
  await expect.element(start).not.toBeInTheDocument();
  await allDay.click();
  await expect.element(start).toHaveValue("00:30");
});

/** The width a time input needs to show its whole value, measured on a copy left at its intrinsic width. */
function intrinsicWidth(input: HTMLInputElement): number {
  const copy = input.cloneNode() as HTMLInputElement;
  copy.value = input.value;
  copy.style.width = "auto";
  copy.style.position = "absolute";
  input.parentElement?.append(copy);
  const width = copy.getBoundingClientRect().width;
  copy.remove();
  return width;
}

test.each([
  [375, 311],
  [375, 240],
  [1024, 600],
])("shows whole 12-hour opening times at a %ipx viewport in a %ipx form", async (viewport, formWidth) => {
  await page.viewport(viewport, 800);
  render(
    <div style={{ width: formWidth }}>
      <BookingTimeFormatProvider timeFormat="H12">
        <Editor openingHours={[{ dayOfWeek: 1, start: "08:00", end: "17:00" }]} />
      </BookingTimeFormatProvider>
    </div>,
  );
  await expect.element(page.getByLabelText("Opening start")).toHaveValue("08:00");
  const inputs = [...document.querySelectorAll<HTMLInputElement>('input[type="time"]')];
  expect(inputs).toHaveLength(2);
  for (const input of inputs) {
    const width = input.getBoundingClientRect().width;
    expect(width).toBeGreaterThanOrEqual(intrinsicWidth(input));
    // The desktop layout keeps its 8rem time inputs.
    if (viewport >= 768) expect(width).toBe(128);
  }
});
