import { createMemoryHistory, createRootRoute, createRouter, RouterContextProvider } from "@tanstack/react-router";
import type { PropsWithChildren } from "react";
import { beforeAll as beforeBookingCatalog } from "vitest";
import appI18n from "@/modules/common/i18n";

beforeBookingCatalog(async () => {
  appI18n.addResourceBundle(
    "en-US",
    "booking",
    (await import("@/modules/common/i18n/locales/en-US/booking.json")).default,
  );
});

import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Profiler, useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { createRealI18nWrapper } from "@/__tests__/helpers/realI18n";
import { proposeDayRange, timelinePolicy } from "@/modules/booking/creation/timelineRange";
import { sliceAcrossZonedDay } from "@/modules/booking/domain/bookingTime";
import bookingEnglish from "@/modules/common/i18n/locales/en-US/booking.json";
import commonEnglish from "@/modules/common/i18n/locales/en-US/common.json";
import { DayTimeline, DayTimelineEventCard, type DayTimelineViewState } from "./DayTimeline";
import { dayTimelineEvents, LONG_ITEM_NAME } from "./DayTimeline.fixtures";
import { useDayTimelineScrollSync } from "./useDayTimelineScrollSync";

async function timelineWrapper() {
  const I18nWrapper = await createRealI18nWrapper({
    resources: { booking: bookingEnglish, common: commonEnglish },
    defaultNS: "common",
  });
  const router = createRouter({ routeTree: createRootRoute(), history: createMemoryHistory() });
  return function TimelineWrapper({ children }: PropsWithChildren) {
    return (
      <RouterContextProvider router={router}>
        <I18nWrapper>{children}</I18nWrapper>
      </RouterContextProvider>
    );
  };
}

describe("DayTimeline table row", () => {
  it("synchronizes differently sized rows in either direction without React renders or scroll echoes", async () => {
    const onRender = vi.fn();
    const sync: { current?: ReturnType<typeof useDayTimelineScrollSync> } = {};
    function Rows() {
      const [viewState, setViewState] = useState<DayTimelineViewState>({ zoom: 1, centerMinute: 780 });
      const scrollSync = useDayTimelineScrollSync();
      sync.current = scrollSync;
      return (
        <Profiler id="timelines" onRender={onRender}>
          {["First", "Second"].map((itemName) => (
            <DayTimeline
              key={itemName}
              itemName={itemName}
              date="2026-09-06"
              timezone="Europe/Berlin"
              events={[]}
              startWindow={480}
              endWindow={1080}
              viewState={viewState}
              onViewStateChange={setViewState}
              scrollSync={scrollSync}
            />
          ))}
        </Profiler>
      );
    }
    render(<Rows />);
    const scrollers = screen.getAllByTestId("day-timeline-scroller");
    for (const [index, scroller] of scrollers.entries()) {
      Object.defineProperties(scroller, {
        scrollWidth: { value: index === 0 ? 2400 : 3000, configurable: true },
        clientWidth: { value: 600, configurable: true },
      });
    }
    onRender.mockClear();
    const scrollSync = sync.current;
    if (!scrollSync) throw new Error("Scroll synchronization was not initialized");
    scrollers[0].scrollLeft = 400;
    scrollSync.scroll(scrollers[0]);
    await waitFor(() => expect(scrollers[1].scrollLeft).toBeCloseTo(575));
    scrollSync.scroll(scrollers[1]);
    expect(scrollers[0].scrollLeft).toBe(400);
    scrollers[1].scrollLeft = 1200;
    scrollSync.scroll(scrollers[1]);
    await waitFor(() => expect(scrollers[0].scrollLeft).toBeCloseTo(900));
    expect(onRender).not.toHaveBeenCalled();
  });

  it("keeps the item name and time on short duration-sized cards by dropping the booker badge first", async () => {
    const wrapper = await timelineWrapper();
    const event = {
      id: "sized-card",
      kind: "booking",
      privacy: "full",
      title: "Confocal microscope",
      bookedBy: "Ada Lovelace",
      item: { name: "Confocal microscope", globalId: "IN123" },
      canEdit: false,
      startMinute: 480,
      endMinute: 540,
    } as const;
    const card = (fitHeight: number) =>
      render(
        <DayTimelineEventCard
          date="2026-08-17"
          event={event}
          timezone="UTC"
          compactCards={false}
          variant="timeline"
          fitHeight={fitHeight}
        />,
        { wrapper },
      );

    const short = card(56);
    expect(short.container.querySelector("[data-event-time]")).toBeInTheDocument();
    expect(within(short.container).queryByText("Ada Lovelace")).not.toBeInTheDocument();
    expect(within(short.container).getByText("Confocal microscope", { selector: "span[title]" })).toHaveClass(
      "truncate",
    );
    short.unmount();

    const tall = card(112);
    expect(within(tall.container).getByText("Ada Lovelace")).toBeInTheDocument();
    expect(within(tall.container).getByText("Confocal microscope", { selector: "span[title]" })).toHaveClass(
      "line-clamp-2",
    );
  });

  it.each([true, false, undefined])(
    "gates expanded item links on configuration access (%s)",
    async (canViewConfiguration) => {
      const user = userEvent.setup();
      const wrapper = await timelineWrapper();

      render(
        <DayTimelineEventCard
          date="2026-08-17"
          event={{
            id: "flow-card",
            kind: "booking",
            privacy: "full",
            title: "Confocal microscope",
            bookedBy: "Ada",
            item: {
              name: "Confocal microscope",
              canViewConfiguration,
              globalId: "IN123",
              location: { name: "Imaging lab", globalId: "IC123" },
            },
            canEdit: false,
            notes: "Cell imaging",
            startMinute: 480,
            endMinute: 540,
          }}
        />,
        { wrapper },
      );

      expect(screen.queryByText("08/17/2026")).not.toBeInTheDocument();
      expect(screen.getByText("08:00 AM–09:00 AM")).toBeVisible();
      const details = screen.getByRole("button", {
        name: "Show details for Confocal microscope · Ada, 08:00 AM–09:00 AM",
      });
      details.focus();
      await user.keyboard("{Enter}");

      expect(details).toHaveAttribute("aria-expanded", "true");
      const popup = screen.getByRole("dialog", { name: "08:00 AM–09:00 AM" });
      expect(within(popup).getByText("08/17/2026")).toBeVisible();
      expect(within(popup).queryByText("Start")).not.toBeInTheDocument();
      expect(within(popup).queryByText("End")).not.toBeInTheDocument();
      expect(within(popup).getByText("Cell imaging")).toBeVisible();
      expect(within(popup).getByText("Ada")).toBeVisible();
      if (canViewConfiguration) {
        expect(within(popup).getByRole("link", { name: "Confocal microscope" })).toHaveAttribute(
          "href",
          "/booking/bookable-items/IN123",
        );
        expect(within(popup).getByRole("link", { name: "Open inventory record IN123" })).toHaveAttribute(
          "href",
          "/globalId/IN123",
        );
      } else {
        expect(within(popup).getByText("Confocal microscope")).toBeVisible();
        expect(within(popup).queryByRole("link", { name: "Confocal microscope" })).not.toBeInTheDocument();
        expect(within(popup).queryByRole("link", { name: "Open inventory record IN123" })).not.toBeInTheDocument();
      }
      expect(within(popup).getByRole("link", { name: "Imaging lab" })).toHaveAttribute("href", "/globalId/IC123");
    },
  );

  it("elides the next-day date when a compact booking ends at midnight", async () => {
    const wrapper = await timelineWrapper();
    render(
      <DayTimelineEventCard
        date="2026-08-17"
        timezone="UTC"
        event={{
          id: "midnight-card",
          kind: "booking",
          privacy: "full",
          title: "Evening acquisition",
          bookedBy: "Ada",
          item: { name: "Microscope", globalId: "IN123" },
          canEdit: false,
          startMinute: 23 * 60,
          endMinute: 24 * 60,
        }}
      />,
      { wrapper },
    );
    expect(screen.queryByText("08/17/2026–08/18/2026")).not.toBeInTheDocument();
    expect(screen.getByText("11:00 PM–12:00 AM (+1)")).toBeVisible();
  });

  it("shows both dates and day offsets for an event crossing the displayed day", async () => {
    const user = userEvent.setup();
    const wrapper = await timelineWrapper();

    render(
      <DayTimelineEventCard
        date="2026-08-17"
        event={{
          id: "overnight-card",
          kind: "booking",
          privacy: "full",
          title: "Overnight acquisition",
          bookedBy: "Ada",
          item: { name: "Confocal microscope", globalId: "IN123" },
          canEdit: false,
          notes: "Long-running acquisition",
          startMinute: -30,
          endMinute: 24 * 60 + 90,
        }}
      />,
      { wrapper },
    );

    expect(screen.getByText("08/16/2026–08/18/2026")).toBeVisible();
    expect(screen.getByText("11:30 PM (-1)–01:30 AM (+1)")).toBeVisible();
    const details = screen.getByRole("button", {
      name: "Show details for Overnight acquisition · Ada, 11:30 PM (-1)–01:30 AM (+1)",
    });
    await user.click(details);

    const popup = screen.getByRole("dialog", { name: "11:30 PM (-1)–01:30 AM (+1)" });
    expect(within(popup).getByText("Start")).toBeVisible();
    expect(within(popup).getByText("08/16/2026 · 11:30 PM (-1)")).toBeVisible();
    expect(within(popup).getByText("End")).toBeVisible();
    expect(within(popup).getByText("08/18/2026 · 01:30 AM (+1)")).toBeVisible();
    expect(within(popup).getByText("26 hours")).toBeVisible();
  });

  it("uses the item name in its accessible label and hides detail controls", async () => {
    const wrapper = await timelineWrapper();

    render(
      <DayTimeline
        date="2026-08-17"
        timezone="Europe/Berlin"
        events={[]}
        startWindow={0}
        endWindow={24 * 60}
        itemName="Confocal microscope"
        variant="table-row"
      />,
      { wrapper },
    );

    expect(
      screen.getByRole("region", {
        name: "24-hour calendar for Confocal microscope on Monday, August 17, 2026 in Europe/Berlin",
      }),
    ).toBeVisible();
    expect(screen.queryByRole("group", { name: "Timeline zoom" })).not.toBeInTheDocument();
  });

  it("closes event details when another card or the surrounding page is clicked", async () => {
    const user = userEvent.setup();
    const wrapper = await timelineWrapper();
    render(
      <DayTimeline
        date="2026-08-17"
        timezone="Europe/Berlin"
        events={dayTimelineEvents.map((event) =>
          event.kind === "blockout"
            ? { ...event, createdBy: "Morgan Ellis (mellis)", notes: "Laser alignment" }
            : event,
        )}
        startWindow={0}
        endWindow={24 * 60}
        renderEventActions={(event) => <button type="button">{`Manage ${event.id}`}</button>}
        renderBlockoutActions={(event) => <button type="button">{`Manage ${event.id}`}</button>}
      />,
      { wrapper },
    );

    expect(screen.queryByRole("button", { name: "Manage editable" })).not.toBeInTheDocument();
    const editable = screen.getByRole("button", {
      name: `Show details for ${LONG_ITEM_NAME} · Ada Lovelace · Ada Lovelace, 09:30 AM–10:30 AM`,
    });
    await user.click(editable);
    expect(screen.getByRole("button", { name: "Manage editable" })).toBeVisible();

    const readonly = screen.getByRole("button", {
      name: "Show details for Electron microscope · Grace Hopper, 09:45 AM–10:45 AM",
    });
    await user.click(readonly);
    expect(screen.getByRole("button", { name: "Manage readonly" })).toBeVisible();
    expect(screen.queryByRole("button", { name: "Manage editable" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Zoom in" }));
    expect(screen.queryByRole("button", { name: "Manage readonly" })).not.toBeInTheDocument();

    await user.click(editable);
    const editablePopup = screen.getByRole("dialog", { name: "09:30 AM–10:30 AM" });
    await user.click(
      within(editablePopup).getByRole("button", {
        name: `Hide details for ${LONG_ITEM_NAME} · Ada Lovelace · Ada Lovelace, 09:30 AM–10:30 AM`,
      }),
    );
    expect(screen.queryByRole("button", { name: "Manage editable" })).not.toBeInTheDocument();
    expect(editable).toHaveFocus();

    await user.click(screen.getByRole("button", { name: "Show details for Busy, 12:00 PM–01:00 PM" }));
    expect(screen.getByRole("button", { name: "Manage busy" })).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Show details for Scheduled maintenance, 11:00 AM–12:00 PM" }));
    expect(screen.queryByRole("button", { name: "Manage busy" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Manage blockout" })).toBeVisible();
    const blockoutPopup = screen.getByRole("dialog", { name: "11:00 AM–12:00 PM" });
    expect(within(blockoutPopup).getByText("Laser alignment")).toBeVisible();
    expect(within(blockoutPopup).getByText("Morgan Ellis (mellis)")).toBeVisible();
    expect(within(blockoutPopup).queryByText("Booked by")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Zoom out" }));
    expect(screen.queryByRole("button", { name: "Manage blockout" })).not.toBeInTheDocument();
  });

  it("renders clock-change bookings with distinct offsets and selectable elapsed positions", async () => {
    const user = userEvent.setup();
    const wrapper = await timelineWrapper();
    const onRangeSelect = vi.fn();
    render(
      <DayTimeline
        date="2026-10-25"
        timezone="Europe/Berlin"
        startWindow={0}
        endWindow={1440}
        onRangeSelect={onRangeSelect}
        events={[
          {
            id: "repeated",
            kind: "booking",
            privacy: "full",
            title: "Repeated hour",
            bookedBy: "Ada",
            canEdit: false,
            item: { name: "Scope", globalId: "IN123" },
            ...sliceAcrossZonedDay("2026-10-25T00:45:00Z", "2026-10-25T01:15:00Z", "2026-10-25", "Europe/Berlin"),
          },
          { id: "late", kind: "booking", privacy: "busy", startMinute: 1470, endMinute: 1500 },
        ]}
      />,
      { wrapper },
    );
    expect(screen.getByRole("article", { name: "Repeated hour · Ada, 02:45 AM +02:00–02:15 AM +01:00" })).toBeVisible();
    expect(screen.getByRole("article", { name: "Busy, 11:30 PM +01:00–12:00 AM +01:00 (+1)" })).toBeVisible();
    expect(screen.getByText("02:00 AM +02:00")).toBeVisible();
    expect(screen.getByText("02:00 AM +01:00")).toBeVisible();
    await user.click(
      screen.getByRole("button", { name: "Show details for Repeated hour · Ada, 02:45 AM +02:00–02:15 AM +01:00" }),
    );
    expect(within(screen.getByRole("dialog")).getByText("30 minutes")).toBeVisible();
    await user.keyboard("{Escape}");
    const canvas = screen.getByTestId("day-timeline-canvas");
    vi.spyOn(canvas, "getBoundingClientRect").mockReturnValue({
      x: 0,
      y: 0,
      left: 0,
      top: 0,
      right: 1500,
      bottom: 100,
      width: 1500,
      height: 100,
      toJSON: () => ({}),
    });
    await user.pointer([
      { target: canvas, coords: { clientX: 165 } },
      { keys: "[MouseLeft>]", target: canvas },
      { target: canvas, coords: { clientX: 195 } },
    ]);
    expect(screen.getAllByText("02:45 AM +02:00–02:15 AM +01:00")[0]).toBeVisible();
    await user.pointer("[/MouseLeft]");
    expect(onRangeSelect).toHaveBeenCalledWith({ startMinute: 165, endMinute: 195 }, expect.any(HTMLElement));
  });

  it("snaps drag selection to the resource increment and disables creation while leased", async () => {
    const user = userEvent.setup();
    const wrapper = await timelineWrapper();
    const onRangeSelect = vi.fn();
    const policy = timelinePolicy({
      timezone: "Europe/Berlin",
      slotGranularityMinutes: 15,
      incrementUnit: "MINUTES",
      openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
      maxBookingDurationMinutes: 0,
    });
    const proposeQuarterHours = (anchor: number, pointer: number) =>
      proposeDayRange(
        { startMinute: Math.min(anchor, pointer), endMinute: Math.max(anchor, pointer) },
        "2026-08-17",
        "Europe/Berlin",
        policy,
      );
    const { rerender } = render(
      <DayTimeline
        date="2026-08-17"
        timezone="Europe/Berlin"
        events={[]}
        startWindow={0}
        endWindow={24 * 60}
        variant="table-row"
        proposeSelection={proposeQuarterHours}
        onRangeSelect={onRangeSelect}
      />,
      { wrapper },
    );
    const canvas = screen.getByTestId("day-timeline-canvas");
    vi.spyOn(canvas, "getBoundingClientRect").mockReturnValue({
      x: 0,
      y: 0,
      left: 0,
      top: 0,
      right: 1_440,
      bottom: 100,
      width: 1_440,
      height: 100,
      toJSON: () => ({}),
    });

    await user.pointer([
      { target: canvas, coords: { clientX: 481 } },
      { keys: "[MouseLeft>]", target: canvas },
      { target: canvas, coords: { clientX: 539 } },
    ]);
    expect(screen.getByText("08:00 AM–09:00 AM")).toBeVisible();
    await user.pointer("[/MouseLeft]");
    expect(onRangeSelect).toHaveBeenCalledWith({ startMinute: 480, endMinute: 540 }, expect.any(HTMLElement));

    rerender(
      <DayTimeline
        date="2026-08-17"
        timezone="Europe/Berlin"
        events={[]}
        startWindow={0}
        endWindow={24 * 60}
        variant="table-row"
        proposeSelection={proposeQuarterHours}
        creationDisabled
        onRangeSelect={onRangeSelect}
      />,
    );
    await user.pointer([
      { target: canvas, coords: { clientX: 600 } },
      { keys: "[MouseLeft>]", target: canvas },
      { target: canvas, coords: { clientX: 660 } },
      "[/MouseLeft]",
    ]);
    expect(onRangeSelect).toHaveBeenCalledTimes(1);
  });

  it.each([
    {
      incrementUnit: "MINUTES",
      slotGranularityMinutes: 15,
      startMinute: 600,
      endMinute: 615,
      label: "10:00 AM–10:15 AM",
    },
    {
      incrementUnit: "DAYS",
      slotGranularityMinutes: 1440,
      startMinute: 607,
      endMinute: 2047,
      label: "10:07 AM–10:07 AM (+1)",
    },
  ] as const)(
    "previews and commits the snapped $incrementUnit proposal",
    async ({ incrementUnit, slotGranularityMinutes, startMinute, endMinute, label }) => {
      const user = userEvent.setup();
      const wrapper = await createRealI18nWrapper({
        resources: { booking: bookingEnglish, common: commonEnglish },
        defaultNS: "common",
      });
      const onRangeSelect = vi.fn();
      const policy = timelinePolicy({
        timezone: "UTC",
        slotGranularityMinutes,
        incrementUnit,
        openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
        maxBookingDurationMinutes: 0,
      });
      render(
        <DayTimeline
          date="2026-08-17"
          timezone="UTC"
          events={[]}
          startWindow={0}
          endWindow={1440}
          proposeSelection={(anchor, pointer) =>
            proposeDayRange(
              { startMinute: Math.min(anchor, pointer), endMinute: Math.max(anchor, pointer) },
              "2026-08-17",
              "UTC",
              policy,
            )
          }
          onRangeSelect={onRangeSelect}
        />,
        { wrapper },
      );
      const canvas = screen.getByTestId("day-timeline-canvas");
      vi.spyOn(canvas, "getBoundingClientRect").mockReturnValue({
        x: 0,
        y: 0,
        left: 0,
        top: 0,
        right: 1440,
        bottom: 100,
        width: 1440,
        height: 100,
        toJSON: () => ({}),
      });
      await user.pointer([
        { target: canvas, coords: { clientX: 607 } },
        { keys: "[MouseLeft>]", target: canvas },
      ]);
      expect(screen.getByText(label)).toBeVisible();
      await user.pointer("[/MouseLeft]");
      expect(onRangeSelect).toHaveBeenCalledWith({ startMinute, endMinute }, expect.any(HTMLElement));
    },
  );

  it("preserves parenthesized suffixes in the booker display name", async () => {
    const wrapper = await timelineWrapper();
    render(
      <DayTimelineEventCard
        date="2026-08-17"
        timezone="UTC"
        event={{
          id: "named",
          kind: "booking",
          privacy: "full",
          title: "Scope",
          bookedBy: "Ada Lovelace (Visiting)",
          item: { name: "Scope", globalId: "IN123" },
          canEdit: false,
          startMinute: 480,
          endMinute: 540,
        }}
      />,
      { wrapper },
    );
    expect(screen.getByText("Ada Lovelace (Visiting)").parentElement).toHaveAttribute(
      "title",
      "Ada Lovelace (Visiting)",
    );
    expect(screen.getByRole("button", { name: /Scope.*Ada Lovelace \(Visiting\)/ })).toBeVisible();
  });

  it("shades closed periods behind events and fully shades a closed day", async () => {
    const wrapper = await timelineWrapper();
    const timeline = (closedPeriods: ReadonlyArray<{ startMinute: number; endMinute: number }> | undefined) => (
      <DayTimeline
        date="2026-08-17"
        timezone="Europe/Berlin"
        events={[
          {
            id: "early",
            kind: "booking",
            privacy: "busy",
            startMinute: 7 * 60,
            endMinute: 8 * 60,
          },
        ]}
        closedPeriods={closedPeriods}
        startWindow={0}
        endWindow={24 * 60}
        variant="table-row"
      />
    );
    const { rerender } = render(timeline(undefined), { wrapper });
    expect(screen.queryAllByTestId("day-timeline-closed-hours")).toHaveLength(0);

    rerender(
      timeline([
        { startMinute: -30, endMinute: 9 * 60 },
        { startMinute: 17 * 60, endMinute: 25 * 60 },
        { startMinute: 600, endMinute: 600 },
      ]),
    );
    const closed = screen.getAllByTestId("day-timeline-closed-hours");
    expect(closed).toHaveLength(2);
    expect(closed[0]).toHaveStyle({ left: "0%", width: "37.5%" });
    // jsdom, like browsers, rounds percentages when it serializes inline styles.
    expect(Number.parseFloat(closed[1].style.left)).toBeCloseTo(((17 * 60) / 1440) * 100, 3);
    expect(Number.parseFloat(closed[1].style.width)).toBeCloseTo(((7 * 60) / 1440) * 100, 3);
    expect(document.querySelector('[data-event-id="early"]')).toBeInTheDocument();

    rerender(timeline([{ startMinute: 0, endMinute: 24 * 60 }]));
    expect(screen.getByTestId("day-timeline-closed-hours")).toHaveStyle({ left: "0%", width: "100%" });
    expect(document.querySelector('[data-event-id="early"]')).toBeInTheDocument();
  });
});

it("shades past dates fully and future dates not at all without a Now marker", () => {
  const { rerender } = render(
    <DayTimeline date="2000-01-01" timezone="UTC" startWindow={0} endWindow={1440} events={[]} />,
  );
  const canvas = screen.getByTestId("day-timeline-canvas");
  expect(canvas.querySelector('[data-past-time="horizontal"]')).toHaveStyle({ width: "100%" });
  expect(canvas.querySelector('[data-past-time="horizontal"]')).toHaveClass("pointer-events-none");
  expect(screen.queryByTestId("day-timeline-now")).not.toBeInTheDocument();
  rerender(<DayTimeline date="2099-01-01" timezone="UTC" startWindow={0} endWindow={1440} events={[]} />);
  expect(screen.getByTestId("day-timeline-canvas").querySelector('[data-past-time="horizontal"]')).toHaveStyle({
    width: "0%",
  });
  expect(screen.queryByTestId("day-timeline-now")).not.toBeInTheDocument();
});
