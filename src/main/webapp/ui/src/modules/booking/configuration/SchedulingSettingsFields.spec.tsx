import "@/modules/common/styles/index.css";
import { useForm } from "@formisch/react";
import { cleanup, render } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";
import { page } from "vitest/browser";
import { SchedulingSettingsFields } from "./SchedulingSettingsFields";
import { SchedulingSettingsSchema } from "./schedulingSettingsSchema";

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
  return <SchedulingSettingsFields form={form} layout="inline" />;
}

/** Each inline row's label and control boxes, read from the rendered fieldset. The paired gap fields share a row. */
function rowBoxes() {
  const rows = [
    ...page.getByRole("group", { name: "Scheduling rules" }).element().querySelectorAll(":scope > div"),
  ].filter((row) => !row.querySelector(":scope > [data-setting]"));
  return rows.map((row) => {
    const [label, control] = [...row.children].map((child) => child.getBoundingClientRect());
    return { label, control };
  });
}

afterEach(cleanup);

test("lines every inline settings row up in a shared label column when wide", async () => {
  render(
    <div style={{ width: 900 }}>
      <Fields />
    </div>,
  );

  await expect.element(page.getByRole("group", { name: "Scheduling rules" })).toBeVisible();
  await expect
    .poll(() => {
      const rows = rowBoxes();
      return {
        rows: rows.length > 1,
        sameControlColumn: rows.every(({ control }) => Math.abs(control.left - rows[0].control.left) < 1),
        // 12rem label column plus the group's 2rem gutter.
        wideLabelColumn: rows.every(({ label, control }) => control.left - label.left >= 222),
      };
    })
    .toEqual({ rows: true, sameControlColumn: true, wideLabelColumn: true });
});

test("stacks inline settings rows when narrow", async () => {
  render(
    <div style={{ width: 420 }}>
      <Fields />
    </div>,
  );

  await expect.poll(() => rowBoxes().every(({ label, control }) => control.top >= label.bottom - 1)).toBe(true);
});
