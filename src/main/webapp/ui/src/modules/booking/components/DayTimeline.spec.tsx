import "@/modules/common/styles/index.css";
import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { DayTimeline } from "./DayTimeline";
import { LONG_ITEM_NAME } from "./DayTimeline.fixtures";
import { DayTimelineStory } from "./DayTimeline.story";
import { DayTimelinePage } from "./pageObjects/DayTimelinePage";

const timeline = new DayTimelinePage();

// Scroller containment is the desktop layout; mobile uses a viewport-wide bottom sheet.
beforeEach(async () => page.viewport(1280, 900));
afterEach(cleanup);

function bounds(locator: ReturnType<DayTimelinePage["popup"]>) {
  return locator.element().getBoundingClientRect();
}

describe("DayTimeline expanded cards", () => {
  test("fits the popup inside a narrow timeline scroller", async () => {
    render(<DayTimelineStory width={320} />);
    await timeline.open(LONG_ITEM_NAME);

    await expect
      .poll(() => {
        const scroller = bounds(timeline.scroller);
        const popup = bounds(timeline.popup("09:30–10:30"));
        return {
          left: popup.left >= scroller.left - 1,
          right: popup.right <= scroller.right + 1,
          width: popup.width <= scroller.width + 1,
        };
      })
      .toEqual({ left: true, right: true, width: true });
  });

  test("places the duration on the time line", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);

    const popup = timeline.popup("09:30–10:30");
    const period = popup.getByRole("heading", { name: "09:30–10:30" });
    const duration = popup.getByText("1 hour", { exact: true });
    await expect.element(duration).toBeVisible();
    const periodBox = period.element().getBoundingClientRect();
    const durationBox = duration.element().getBoundingClientRect();
    expect(duration.element().parentElement).toBe(period.element().parentElement);
    expect(durationBox.left).toBeGreaterThanOrEqual(periodBox.right);
    expect(durationBox.top).toBeLessThan(periodBox.bottom);
  });

  test("keeps a sticky popup within the scroller when its trigger scrolls away", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);
    const scroller = timeline.scroller.element() as HTMLElement;
    scroller.scrollLeft = scroller.scrollWidth;
    scroller.dispatchEvent(new Event("scroll"));

    await expect
      .poll(() => {
        const scrollerBounds = scroller.getBoundingClientRect();
        const popup = bounds(timeline.popup("09:30–10:30"));
        return popup.left >= scrollerBounds.left - 1 && popup.right <= scrollerBounds.right + 1;
      })
      .toBe(true);
  });

  test("keeps only one overlapping popup open and restores focus when it closes", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);
    await expect.element(timeline.popup("09:30–10:30")).toBeVisible();

    await timeline.openWithKeyboard("Electron microscope · Grace Hopper");

    await expect.element(timeline.popup("09:30–10:30")).not.toBeInTheDocument();
    await expect.element(timeline.popup("09:45–10:45")).toBeVisible();

    await timeline.close("09:45–10:45", "Electron microscope · Grace Hopper");
    await expect.element(timeline.popup("09:45–10:45")).not.toBeInTheDocument();
    await expect.element(timeline.trigger("Electron microscope · Grace Hopper")).toHaveFocus();
  });

  test("closes on outside press and Escape while preserving event privacy rules", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);
    const booking = timeline.popup("09:30–10:30");
    await expect.element(booking.getByText("Ada Lovelace")).toBeVisible();
    await expect.element(booking.getByText("Cell imaging with the 63x oil objective.")).toBeVisible();
    await expect.element(booking.getByRole("link", { name: "View details" })).toBeVisible();
    await expect.element(booking.getByRole("link", { name: "Edit" })).toBeVisible();

    await timeline.outsideButton.click();
    await expect.element(booking).not.toBeInTheDocument();
    await expect.element(timeline.trigger(LONG_ITEM_NAME)).toHaveFocus();

    await timeline.open("Scheduled maintenance");
    const blockout = timeline.popup("11:00–12:00");
    await expect.element(blockout.getByText("Laser alignment and inspection.")).toBeVisible();
    await expect.element(blockout.getByText("Booked by")).not.toBeInTheDocument();
    await expect.element(blockout.getByRole("link", { name: "View details" })).not.toBeInTheDocument();
    await timeline.pressEscape();
    await expect.element(blockout).not.toBeInTheDocument();
    await expect.element(timeline.trigger("Scheduled maintenance")).toHaveFocus();

    await timeline.open("Busy");
    await expect.element(page.getByText("Booked by")).not.toBeInTheDocument();
    await expect.element(page.getByText("Cell imaging with the 63x oil objective.")).not.toBeInTheDocument();
    await expect.element(page.getByText("Read-only booking purpose.")).not.toBeInTheDocument();
  });

  test("toggles the busy card from the keyboard and dismisses it with Escape or an outside press", async () => {
    render(<DayTimelineStory />);
    const toggle = timeline.busyToggle;
    toggle.element().focus();

    await userEvent.keyboard("{Enter}");
    await expect.element(toggle).toHaveAttribute("aria-expanded", "true");
    await userEvent.keyboard(" ");
    await expect.element(toggle).toHaveAttribute("aria-expanded", "false");
    await userEvent.keyboard(" ");
    await expect.element(toggle).toHaveAttribute("aria-expanded", "true");

    await timeline.pressEscape();
    await expect.element(toggle).toHaveAttribute("aria-expanded", "false");
    await expect.element(toggle).toHaveFocus();

    await toggle.click();
    await expect.element(toggle).toHaveAttribute("aria-expanded", "true");
    await timeline.outsideButton.click();
    await expect.element(toggle).toHaveAttribute("aria-expanded", "false");
    await expect.element(toggle).toHaveFocus();
  });

  test("has no accessibility violations with an expanded event", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);

    await expect.element(timeline.scroller).not.toHaveAttribute("aria-hidden");
    await expectNoAxeViolations();
  });
});

describe("DayTimeline touch navigation", () => {
  test("sets touch action for scrolling unless active range selection owns the gesture", async () => {
    const timelineProps = {
      date: "2026-08-17",
      timezone: "UTC",
      events: [],
      startWindow: 0,
      endWindow: 1440,
      showZoomControls: false,
    };
    const { rerender } = render(
      <div style={{ width: 320 }}>
        <DayTimeline {...timelineProps} />
      </div>,
    );
    const scroller = page.getByTestId("day-timeline-scroller");
    const canvas = page.getByTestId("day-timeline-canvas");

    await expect
      .poll(() => {
        const element = scroller.element();
        return element.scrollWidth > element.clientWidth;
      })
      .toBe(true);
    await expect.poll(() => getComputedStyle(canvas.element()).touchAction).toBe("auto");

    rerender(
      <div style={{ width: 320 }}>
        <DayTimeline {...timelineProps} creationDisabled onRangeSelect={() => undefined} />
      </div>,
    );
    await expect.poll(() => getComputedStyle(canvas.element()).touchAction).toBe("auto");

    rerender(
      <div style={{ width: 320 }}>
        <DayTimeline {...timelineProps} onRangeSelect={() => undefined} />
      </div>,
    );
    await expect.poll(() => getComputedStyle(canvas.element()).touchAction).toBe("none");
  });
});
