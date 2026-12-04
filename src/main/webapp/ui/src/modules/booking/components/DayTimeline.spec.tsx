import "@/modules/common/styles/index.css";
import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { currentWallClock } from "@/modules/booking/domain/bookingTime";
import { DayTimeline, type DayTimelineEvent } from "./DayTimeline";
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
        const popup = bounds(timeline.popup("09:30 AM–10:30 AM"));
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

    const popup = timeline.popup("09:30 AM–10:30 AM");
    const period = popup.getByRole("heading", { name: "09:30 AM–10:30 AM" });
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
        const popup = bounds(timeline.popup("09:30 AM–10:30 AM"));
        return popup.left >= scrollerBounds.left - 1 && popup.right <= scrollerBounds.right + 1;
      })
      .toBe(true);
  });

  test("keeps the mobile bottom sheet inside the viewport when its trigger scrolls away", async () => {
    await page.viewport(390, 844);
    render(<DayTimelineStory width={320} />);
    await timeline.open(LONG_ITEM_NAME);

    const expectSheetInViewport = async () => {
      await expect
        .poll(() => {
          const popup = bounds(timeline.popup("09:30 AM–10:30 AM"));
          return {
            left: popup.left,
            right: popup.right,
            bottom: popup.bottom,
            topOnScreen: popup.top >= 0,
          };
        })
        .toEqual({ left: 0, right: 390, bottom: 844, topOnScreen: true });
    };
    await expectSheetInViewport();

    const scroller = timeline.scroller.element();
    scroller.scrollLeft = scroller.scrollWidth;
    scroller.dispatchEvent(new Event("scroll"));
    await expectSheetInViewport();
    await timeline.pressEscape();
    await expect.element(timeline.popup("09:30 AM–10:30 AM")).not.toBeInTheDocument();
    await expect.element(timeline.trigger(LONG_ITEM_NAME)).toHaveFocus();
  });

  test("keeps only one overlapping popup open and restores focus when it closes", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);
    await expect.element(timeline.popup("09:30 AM–10:30 AM")).toBeVisible();

    await timeline.openWithKeyboard("Electron microscope · Grace Hopper");

    await expect.element(timeline.popup("09:30 AM–10:30 AM")).not.toBeInTheDocument();
    await expect.element(timeline.popup("09:45 AM–10:45 AM")).toBeVisible();

    await timeline.close("09:45 AM–10:45 AM", "Electron microscope · Grace Hopper");
    await expect.element(timeline.popup("09:45 AM–10:45 AM")).not.toBeInTheDocument();
    await expect.element(timeline.trigger("Electron microscope · Grace Hopper")).toHaveFocus();
  });

  test("accepts a named timezone alias in Temporal and instrument-time tooltip", async () => {
    const startInstant = "2026-08-17T07:30:00Z";
    const endInstant = "2026-08-17T08:30:00Z";
    const event: DayTimelineEvent = {
      id: "cross-zone",
      kind: "booking",
      privacy: "full",
      title: "Cross-zone booking",
      bookedBy: "Ada Lovelace",
      item: { name: "Confocal microscope", globalId: "IN123" },
      canEdit: true,
      notes: "Cross-zone run",
      startMinute: 9 * 60 + 30,
      endMinute: 10 * 60 + 30,
      startInstant,
      endInstant,
      instrumentTimeZone: "Asia/Calcutta",
    };
    render(
      <DayTimeline
        date="2026-08-17"
        timezone="Europe/Berlin"
        events={[event]}
        startWindow={7 * 60}
        endWindow={12 * 60}
        showZoomControls={false}
        itemName="Test instruments"
      />,
    );

    const trigger = timeline.trigger("Cross-zone booking");
    await trigger.hover();
    const tooltip = page.getByRole("tooltip");
    await expect.element(tooltip).toBeVisible();
    const expectedInstrumentRange = new Intl.DateTimeFormat("en-US", {
      year: "numeric",
      month: "short",
      day: "numeric",
      hour: "numeric",
      minute: "2-digit",
      timeZoneName: "shortOffset",
      timeZone: "Asia/Calcutta",
    });
    const startDate = new Date(startInstant);
    const endDate = new Date(endInstant);
    await expect
      .element(tooltip)
      .toHaveTextContent(
        `Instrument time: ${expectedInstrumentRange.format(startDate)}–${expectedInstrumentRange.format(endDate)} (Asia/Calcutta)`,
      );
    expect(currentWallClock(startInstant, "Asia/Calcutta")).toEqual({ date: "2026-08-17", minute: 13 * 60 });
    expect(currentWallClock(endInstant, "Asia/Calcutta")).toEqual({ date: "2026-08-17", minute: 14 * 60 });
    await expect.element(tooltip).toMatchTextContent("Asia/Calcutta");
    await expect.element(tooltip).not.toMatchTextContent("Cross-zone run");

    await trigger.click();
    const booking = timeline.popup("09:30 AM–10:30 AM");
    await expect.element(booking).toBeVisible();
    await expect.element(booking.getByText("Cross-zone run")).toBeVisible();
  });

  test("shows both offsets when an instrument booking crosses the repeated DST hour", async () => {
    const startInstant = "2026-11-01T05:30:00Z";
    const endInstant = "2026-11-01T06:30:00Z";
    const event: DayTimelineEvent = {
      id: "dst-booking",
      kind: "booking",
      privacy: "full",
      title: "DST booking",
      bookedBy: "Ada Lovelace",
      item: { name: "Confocal microscope", globalId: "IN123" },
      canEdit: false,
      startMinute: 6 * 60 + 30,
      endMinute: 7 * 60 + 30,
      startInstant,
      endInstant,
      instrumentTimeZone: "America/New_York",
    };
    render(
      <DayTimeline
        date="2026-11-01"
        timezone="Europe/Berlin"
        events={[event]}
        startWindow={6 * 60}
        endWindow={9 * 60}
        showZoomControls={false}
        itemName="Test instruments"
      />,
    );

    await timeline.trigger("DST booking").hover();
    const tooltip = page.getByRole("tooltip");
    const formatter = new Intl.DateTimeFormat("en-US", {
      year: "numeric",
      month: "short",
      day: "numeric",
      hour: "numeric",
      minute: "2-digit",
      timeZoneName: "shortOffset",
      timeZone: "America/New_York",
    });
    await expect.element(tooltip).toMatchTextContent(formatter.format(new Date(startInstant)));
    await expect.element(tooltip).toMatchTextContent(formatter.format(new Date(endInstant)));
    await expect.element(tooltip).toMatchTextContent("GMT-4");
    await expect.element(tooltip).toMatchTextContent("GMT-5");
    await expect.element(tooltip).toMatchTextContent("America/New_York");
  });

  test("preserves the outside destination while restoring focus for Escape", async () => {
    render(<DayTimelineStory />);
    await timeline.open(LONG_ITEM_NAME);
    const booking = timeline.popup("09:30 AM–10:30 AM");
    await expect.element(booking.getByText("Ada Lovelace")).toBeVisible();
    await expect.element(booking.getByText("Cell imaging with the 63x oil objective.")).toBeVisible();
    await expect.element(booking.getByRole("link", { name: "View details" })).toBeVisible();
    await expect.element(booking.getByRole("link", { name: "Edit" })).toBeVisible();

    await timeline.outsideInput.click();
    await expect.element(booking).not.toBeInTheDocument();
    await expect.element(timeline.outsideInput).toHaveFocus();

    await timeline.open("Scheduled maintenance");
    const blockout = timeline.popup("11:00 AM–12:00 PM");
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

    await timeline.outsideInput.click();
    await expect.element(timeline.outsideInput).toHaveFocus();
  });

  test("toggles the busy card from the keyboard and dismisses it with Escape or an outside press that keeps its destination", async () => {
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
    await timeline.outsideInput.click();
    await expect.element(toggle).toHaveAttribute("aria-expanded", "false");
    await expect.element(timeline.outsideInput).toHaveFocus();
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
