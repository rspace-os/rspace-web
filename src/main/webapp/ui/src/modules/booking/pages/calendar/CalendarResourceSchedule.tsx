import { Temporal } from "@js-temporal/polyfill";
import { Link } from "@tanstack/react-router";
import { EyeIcon, PlusIcon } from "lucide-react";
import * as React from "react";
import { useTranslation } from "react-i18next";
import { BookableItemName } from "@/modules/booking/components/BookableItemName";
import { DayTimeline, type DayTimelineViewState } from "@/modules/booking/components/DayTimeline";
import { toTimelineEvent } from "@/modules/booking/components/toTimelineEvent";
import { useDayTimelineScrollSync } from "@/modules/booking/components/useDayTimelineScrollSync";
import type { BookableItemOption } from "@/modules/booking/creation/bookableItemOption";
import { proposeDragRange, timelinePolicy } from "@/modules/booking/creation/timelineRange";
import { closedDayRanges, unavailableDayRanges } from "@/modules/booking/domain/availability";
import type { BookingListDocument } from "@/modules/booking/domain/booking";
import { zonedDayBounds } from "@/modules/booking/domain/bookingTime";
import { useBookingNow } from "@/modules/booking/domain/useBookingNow";
import { epochMillisecondsOf } from "@/modules/common/time/instant";
import { Button, buttonVariants } from "@/modules/common/ui/button";
import { InventoryItem, InventoryLocationLink } from "@/modules/common/ui/inventory-item";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/modules/common/ui/tooltip";
import { cn } from "@/modules/common/utils/cn";
import { CalendarEventCard } from "./CalendarEventCard";
import {
  actionsFor,
  type BookingCalendarResource,
  type CalendarView,
  formatDate,
  nextFreeRange,
  periodDates,
  resourceLocation,
  scrollCalendarWithArrowKeys,
  timelineEditorPositions,
  useScrollToToday,
} from "./calendarLayoutUtils";
import { BookingEditorsContext } from "./InlineBookingEditor";

function ResourceHeader({ resource }: { resource: BookingCalendarResource }) {
  const { t } = useTranslation("booking");
  return (
    <InventoryItem
      locationPlacement="below"
      name={<BookableItemName name={resource.value.name} globalId={resource.globalId} />}
      globalId={resource.globalId}
      href={`/globalId/${resource.globalId}`}
      idLinkLabel={t("dayTimeline.expanded.openItem", { globalId: resource.globalId })}
      size="xs"
      className="p-0"
    >
      <InventoryLocationLink name={resourceLocation(resource)?.name} globalId={resourceLocation(resource)?.globalId} />
    </InventoryItem>
  );
}

function ResourceDateGrid({
  dates,
  view,
  children,
}: {
  dates: readonly string[];
  view: CalendarView;
  children: React.ReactNode;
}) {
  const { t } = useTranslation("booking");
  return (
    <div
      className="grid min-w-max"
      style={{
        gridTemplateColumns: `12rem repeat(${dates.length}, minmax(${view === "month" ? 54 : 128}px, 1fr))`,
      }}
    >
      <div className="sticky left-0 z-20 border-r border-b bg-muted p-2 text-xs font-semibold">
        {t("calendar.item")}
      </div>
      {dates.map((day) => (
        <div
          key={day}
          data-calendar-date={day}
          className="border-r border-b bg-muted/60 p-2 text-center text-[11px] font-semibold"
        >
          <time dateTime={day}>{formatDate(day, { month: "short", day: "numeric" })}</time>
        </div>
      ))}
      {children}
    </div>
  );
}

export function CalendarResourceSchedule({
  date,
  view,
  events,
  blockingEvents = events,
  resources,
  timezone,
  today,
  availabilityStartMinute,
  availabilityEndMinute,
  resourceConfigurations,
  creationDisabled,
  includeEventResources = false,
  onResourceRangeSelect,
  isLoading = false,
}: {
  date: string;
  view: CalendarView;
  events: readonly BookingListDocument[];
  blockingEvents?: readonly BookingListDocument[];
  resources?: readonly BookingCalendarResource[];
  timezone: string;
  today: string;
  availabilityStartMinute: number;
  availabilityEndMinute: number;
  resourceConfigurations?: readonly BookableItemOption[];
  creationDisabled: boolean;
  includeEventResources?: boolean;
  isLoading?: boolean;
  onResourceRangeSelect?: (
    resource: BookableItemOption,
    range: { startMinute: number; endMinute: number },
    trigger: HTMLElement,
  ) => void;
}) {
  const { t, i18n } = useTranslation("booking");
  const language = i18n.resolvedLanguage ?? i18n.language;
  // Keeps one collator per language; the sorted rows memo keys on it.
  const collator = React.useMemo(() => new Intl.Collator(language), [language]);
  const [timelineViewState, setTimelineViewState] = React.useState<DayTimelineViewState>({
    zoom: 1,
    centerMinute: 13 * 60,
  });
  const timelineScrollSync = useDayTimelineScrollSync();
  const editorPositions = React.useContext(BookingEditorsContext)?.positions;
  const dates = periodDates(date, view);
  // Indexes the events once per change of events, period or editor positions, not on every render.
  const eventsByResourceAndDate = React.useMemo(() => {
    const index = new Map<string, BookingListDocument[]>();
    const boundsByDate = periodDates(date, view).map((day) => {
      const bounds = zonedDayBounds(day, timezone);
      return { day, start: epochMillisecondsOf(bounds.start), end: epochMillisecondsOf(bounds.end) };
    });
    for (const event of events) {
      if (!event.target) continue;
      const occurrence = editorPositions?.get(event.id) ?? event;
      const eventStart = occurrence.start.epochMilliseconds;
      const eventEnd = occurrence.end.epochMilliseconds;
      for (const { day, start, end } of boundsByDate) {
        if (!(eventStart < end && eventEnd > start)) continue;
        const key = `${event.target.globalId}|${day}`;
        const rows = index.get(key) ?? [];
        rows.push(event);
        index.set(key, rows);
      }
    }
    for (const rows of index.values()) rows.sort((left, right) => Temporal.Instant.compare(left.start, right.start));
    return index;
  }, [date, view, events, timezone, editorPositions]);
  const calendarRef = useScrollToToday(date, view, today);
  // Deduplicates and sorts the rows only when the events or the resource list change.
  const resourceRows = React.useMemo(
    () =>
      [
        ...new Map(
          (includeEventResources
            ? [...(resources ?? []), ...events.flatMap((event) => (event.target ? [event.target] : []))]
            : (resources ?? events.flatMap((event) => (event.target ? [event.target] : [])))
          ).map((resource) => [resource.globalId, resource]),
        ).values(),
      ].toSorted((left, right) => collator.compare(left.value.name, right.value.name)),
    [collator, events, includeEventResources, resources],
  );
  // Rebuilds the lookup only when the configurations change; every row reads it.
  const configurationByTarget = React.useMemo(
    () => new Map(resourceConfigurations?.map((configuration) => [configuration.globalId, configuration])),
    [resourceConfigurations],
  );
  // Configurations carry openingHours, so a changed schedule yields new objects here.
  const closedByTarget = React.useMemo(
    () =>
      view === "day"
        ? new Map(
            [...configurationByTarget].map(([globalId, configuration]) => [
              globalId,
              closedDayRanges(configuration, date, timezone),
            ]),
          )
        : new Map<string, ReturnType<typeof closedDayRanges>>(),
    [configurationByTarget, date, timezone, view],
  );
  const viewConfigurationLink = (
    resource: BookingCalendarResource,
    configuration?: BookableItemOption,
    size: "icon-xs" | "icon-sm" = "icon-xs",
  ) => {
    if (configuration?.capabilities?.canEditConfiguration !== true) return null;
    const label = t("bookableItemDetails.view");
    return (
      <Tooltip>
        <TooltipTrigger
          render={
            <Link
              aria-label={label}
              className={cn(buttonVariants({ variant: "outline", size }))}
              data-slot="button"
              to="/booking/bookable-items/$globalId/{-$tab}"
              params={{ globalId: resource.globalId, tab: "details" }}
              search={{}}
            />
          }
        >
          <EyeIcon aria-hidden="true" />
        </TooltipTrigger>
        <TooltipContent role="tooltip" side="left">
          {label}
        </TooltipContent>
      </Tooltip>
    );
  };
  const now = useBookingNow();
  // Each row's Add proposal, computed when its inputs change rather than on every render.
  const proposals = React.useMemo(() => {
    const result = new Map<string, { startMinute: number; endMinute: number }>();
    if (view !== "day") return result;
    for (const resource of resourceRows) {
      const configuration = configurationByTarget.get(resource.globalId);
      if (!configuration) continue;
      const policy = timelinePolicy(configuration);
      const unavailable = unavailableDayRanges(configuration, date, timezone, blockingEvents);
      const propose = (startMinute: number, endMinute: number) =>
        nextFreeRange(date, timezone, startMinute, endMinute, policy, unavailable, now);
      // Items open only outside the viewer's availability window still get the first open slot that day. A
      // multi-day proposal opens a draft; the form checks the complete interval before it can be submitted.
      const proposal = propose(availabilityStartMinute, availabilityEndMinute) ?? propose(0, 24 * 60);
      if (proposal) result.set(resource.globalId, proposal);
    }
    return result;
  }, [
    view,
    resourceRows,
    configurationByTarget,
    blockingEvents,
    date,
    timezone,
    now,
    availabilityStartMinute,
    availabilityEndMinute,
  ]);
  return (
    <section aria-label={t("calendar.layout.resources")} className="py-3" aria-busy={isLoading}>
      <section
        ref={calendarRef}
        className="overflow-x-auto rounded-sm border bg-card"
        // biome-ignore lint/a11y/noNoninteractiveTabindex: This named scroll region supports arrow-key navigation.
        tabIndex={0}
        aria-label={t("calendar.resourceSchedule")}
        onKeyDown={scrollCalendarWithArrowKeys}
      >
        {view === "day" ? (
          <div className="min-w-225 divide-y">
            {resourceRows.map((resource, index) => {
              const resourceEvents = eventsByResourceAndDate.get(`${resource.globalId}|${date}`) ?? [];
              const configuration = configurationByTarget.get(resource.globalId);
              const canCreateBooking = configuration?.capabilities?.canCreateBooking === true;
              const policy = configuration ? timelinePolicy(configuration) : undefined;
              const proposedRange = proposals.get(resource.globalId);
              const renderActions = actionsFor(resourceEvents, timezone, date);
              return (
                <section key={resource.globalId} className="grid grid-cols-[12rem_minmax(0,1fr)_auto]">
                  <header className="sticky left-0 z-10 border-r bg-muted/30 p-1">
                    <ResourceHeader resource={resource} />
                  </header>
                  <div className="relative grid min-h-32 min-w-0">
                    <div className="grid min-w-0" aria-hidden={isLoading || undefined} inert={isLoading}>
                      <DayTimeline
                        date={date}
                        timezone={timezone}
                        events={resourceEvents.map((event) => toTimelineEvent(event, date, timezone))}
                        eventPositions={timelineEditorPositions(editorPositions, date, timezone)}
                        closedPeriods={closedByTarget.get(resource.globalId)}
                        startWindow={availabilityStartMinute}
                        endWindow={availabilityEndMinute}
                        showZoomControls={false}
                        variant="table-row"
                        itemName={resource.value.name}
                        viewState={timelineViewState}
                        onViewStateChange={setTimelineViewState}
                        scrollSync={timelineScrollSync}
                        showScrollbar={index === resourceRows.length - 1}
                        renderEventActions={renderActions}
                        renderBlockoutActions={renderActions}
                        proposeSelection={
                          policy
                            ? (anchor, pointer) => proposeDragRange(anchor, pointer, date, timezone, policy)
                            : undefined
                        }
                        creationDisabled={isLoading || creationDisabled || !canCreateBooking}
                        onRangeSelect={
                          canCreateBooking && configuration && onResourceRangeSelect
                            ? (range, trigger) => onResourceRangeSelect(configuration, range, trigger)
                            : undefined
                        }
                      />
                    </div>
                    {isLoading && <Skeleton aria-hidden="true" className="absolute inset-0 h-full w-full" />}
                  </div>
                  <div className="sticky right-0 z-10 flex flex-col items-center justify-center gap-1 border-l bg-background p-2">
                    <Button
                      type="button"
                      size="icon-sm"
                      variant="outline"
                      disabled={
                        isLoading || creationDisabled || !canCreateBooking || !proposedRange || !onResourceRangeSelect
                      }
                      aria-label={t("calendar.actions.addForItem", { item: resource.value.name })}
                      onClick={(event) => {
                        if (!canCreateBooking || !configuration || !proposedRange || !onResourceRangeSelect) return;
                        onResourceRangeSelect(configuration, proposedRange, event.currentTarget);
                      }}
                    >
                      <PlusIcon aria-hidden="true" />
                    </Button>
                    {viewConfigurationLink(resource, configuration, "icon-sm")}
                  </div>
                </section>
              );
            })}
          </div>
        ) : (
          <ResourceDateGrid dates={dates} view={view}>
            {resourceRows.map((resource) => (
              <React.Fragment key={resource.globalId}>
                <div className="sticky left-0 z-10 border-r border-b bg-background p-1">
                  <div className="space-y-1">
                    <ResourceHeader resource={resource} />
                    {viewConfigurationLink(resource, configurationByTarget.get(resource.globalId))}
                  </div>
                </div>
                {dates.map((day) => (
                  <div key={day} className="min-h-24 space-y-1 border-r border-b p-1">
                    {isLoading ? (
                      <Skeleton aria-hidden="true" className="h-16 w-full" />
                    ) : (
                      (eventsByResourceAndDate.get(`${resource.globalId}|${day}`) ?? []).map((event) => (
                        <CalendarEventCard
                          key={event.id}
                          event={event}
                          date={day}
                          timezone={timezone}
                          compact
                          overlay
                        />
                      ))
                    )}
                  </div>
                ))}
              </React.Fragment>
            ))}
          </ResourceDateGrid>
        )}
      </section>
    </section>
  );
}
export function ResourceScheduleSkeleton({ period }: { period?: { date: string; view: CalendarView } } = {}) {
  const { t } = useTranslation("common");
  const dates = period && period.view !== "day" ? periodDates(period.date, period.view) : undefined;
  return (
    <section className="py-3" aria-label={t("loading")} aria-busy="true">
      <div aria-hidden="true" className="overflow-hidden rounded-sm border">
        {dates && period ? (
          <ResourceDateGrid dates={dates} view={period.view}>
            {[0, 1, 2, 3].map((row) => (
              <React.Fragment key={row}>
                <div className="space-y-1 border-r border-b p-1">
                  <Skeleton className="h-12 w-full" />
                  <Skeleton className="h-6 w-full" />
                </div>
                {dates.map((day) => (
                  <div key={day} className="min-h-24 border-r border-b p-1">
                    <Skeleton className="h-16 w-full" />
                  </div>
                ))}
              </React.Fragment>
            ))}
          </ResourceDateGrid>
        ) : (
          [0, 1, 2, 3].map((row) => (
            <div key={row} className="grid min-w-225 grid-cols-[12rem_minmax(0,1fr)_auto] border-b">
              <div className="border-r p-1">
                <Skeleton className="h-16 w-full" />
              </div>
              <Skeleton className="min-h-32 w-full" />
              <div className="border-l p-2">
                <Skeleton className="h-8 w-8" />
              </div>
            </div>
          ))
        )}
      </div>
    </section>
  );
}
