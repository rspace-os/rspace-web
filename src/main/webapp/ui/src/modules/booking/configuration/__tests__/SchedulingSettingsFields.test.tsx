import { type FormStore, setInput, useForm } from "@formisch/react";
import { act, render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { SchedulingSettingsFields } from "../SchedulingSettingsFields";
import { SchedulingSettingsSchema } from "../schedulingSettingsSchema";

const forms: { current?: FormStore } = {};

function Fields() {
  const form = useForm({
    schema: SchedulingSettingsSchema,
    initialInput: {
      slotGranularityMinutes: 30,
      incrementUnit: "MINUTES",
      openingHours: [{ dayOfWeek: 1, start: "09:00", end: "17:00" }],
      bufferBeforeMinutes: 0,
      bufferAfterMinutes: 0,
      maxBookingDurationMinutes: 90,
      allowDoubleBooking: false,
    },
  });
  forms.current = form;
  return <SchedulingSettingsFields form={form} />;
}

it("rechecks a fixed maximum duration when the increment or its unit changes", () => {
  render(<Fields />);
  const maximum = screen.getByLabelText(/settings\.fields\.maximumDuration$/);
  const set = (path: "slotGranularityMinutes" | "incrementUnit", input: unknown) =>
    act(() => setInput(forms.current as never, { path: [path], input } as never));

  expect(maximum).not.toBeInvalid();
  set("slotGranularityMinutes", 60);
  expect(maximum).toBeInvalid();
  set("incrementUnit", "DAYS");
  expect(maximum).not.toBeInvalid();
  set("incrementUnit", "MINUTES");
  expect(maximum).toBeInvalid();
  set("slotGranularityMinutes", 45);
  expect(maximum).not.toBeInvalid();
});
