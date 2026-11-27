import { ChevronRight, LockKeyhole, Wrench } from "lucide-react";
import * as React from "react";
import { useTranslation } from "react-i18next";
import { useBookingTimeFormat } from "@/modules/booking/domain/bookingDisplayPreferences";
import { instrumentZoneDiffers, zonedDayBounds } from "@/modules/booking/domain/bookingTime";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/modules/common/ui/collapsible";
import { Popover, PopoverContent, PopoverTrigger } from "@/modules/common/ui/popover";
import { UserBadge, userInitials } from "@/modules/common/ui/user-badge";
import { cn } from "@/modules/common/utils/cn";
import { BookingInstrumentTimeTooltip } from "./BookingInstrumentTimeTooltip";
import {
  type DayTimelineActionRenderers,
  type DayTimelineEvent,
  dateForMinute,
  formatDayDate,
  formatMinute,
  formatMinuteWithDayOffset,
  period,
} from "./DayTimelineEvent";
import { ExpandedEventCard } from "./ExpandedEventCard";

function EventIcon({ event }: { event: DayTimelineEvent }) {
  if (event.kind === "blockout") return <Wrench className="size-3.5 shrink-0" aria-hidden="true" />;
  if (event.privacy === "busy") return <LockKeyhole className="size-3.5 shrink-0" aria-hidden="true" />;
  return null;
}

/*
 * Content heights for a duration-sized card, including its 2px slot inset, 2px border and 8px padding:
 * one title line (15px) and the time (14px) always fit a timeline card; the booker badge needs 22px more
 * and a second title line 15px more. The badge goes first, so the item name and time stay readable.
 */
const BADGE_MIN_HEIGHT = 63;
const TWO_LINE_TITLE_MIN_HEIGHT = 78;

export function DayTimelineEventCard({
  event,
  date,
  timezone = "UTC",
  compactCards = true,
  truncateTitle = false,
  fitHeight,
  variant = "flow",
  expanded,
  onExpandedChange,
  collisionBoundary,
  expandedCardClassName,
  portalContainer,
  renderEventActions,
  renderBlockoutActions,
}: {
  event: DayTimelineEvent;
  date: string;
  timezone?: string;
  compactCards?: boolean;
  truncateTitle?: boolean;
  /** The card's pixel height when a timeline sizes it by duration; short cards drop the badge, then title lines. */
  fitHeight?: number;
  variant?: "timeline" | "flow";
  expanded?: boolean;
  onExpandedChange?: (expanded: boolean) => void;
  collisionBoundary?: HTMLElement | null;
  expandedCardClassName?: string;
  portalContainer?: HTMLElement | null;
} & DayTimelineActionRenderers) {
  const { t } = useTranslation("booking");
  const timeFormat = useBookingTimeFormat();
  const detailsId = `${React.useId()}-details`;
  const [internalExpanded, setInternalExpanded] = React.useState(false);
  const [timelineEventElement, setTimelineEventElement] = React.useState<HTMLElement | null>(null);
  const triggerRef = React.useRef<HTMLButtonElement>(null);
  const restoreFocusOnCloseRef = React.useRef(true);
  const isExpanded = expanded ?? internalExpanded;
  const setExpanded = onExpandedChange ?? setInternalExpanded;
  const title = event.kind === "blockout" || event.privacy === "full" ? event.title : t("dayTimeline.event.busy");
  const twoLineTitle =
    !truncateTitle && !compactCards && (fitHeight === undefined || fitHeight >= TWO_LINE_TITLE_MIN_HEIGHT);
  const showBadge = fitHeight === undefined || fitHeight >= BADGE_MIN_HEIGHT;
  const bookerName = event.kind === "booking" && event.privacy === "full" ? event.bookedBy : "";
  const labelledTitle =
    event.kind === "booking" && event.privacy === "full"
      ? t("dayTimeline.event.titleWithBooker", { title, booker: bookerName })
      : title;
  const isBusy = event.kind === "booking" && event.privacy === "busy";
  const notes = event.kind === "booking" && event.privacy === "busy" ? undefined : event.notes;
  const exactPeriod = period(event, date, timezone, timeFormat);
  const accessibleLabel = notes
    ? t("dayTimeline.event.labelWithNotes", { title: labelledTitle, period: exactPeriod, notes })
    : t("dayTimeline.event.label", { title: labelledTitle, period: exactPeriod });
  const isBlockout = event.kind === "blockout";
  const timeline = variant === "timeline";
  const expandsInPlace = isBusy && isExpanded;
  const browserTimezone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  // Aliases such as Asia/Calcutta and Asia/Kolkata are the same zone.
  const instrumentTimezoneDiffers =
    Boolean(event.startInstant) &&
    event.instrumentTimeZone != null &&
    instrumentZoneDiffers(event.instrumentTimeZone, timezone, browserTimezone);
  const startDate = dateForMinute(date, timezone, event.startMinute);
  const endsAtMidnight = formatMinute(date, timezone, event.endMinute) === "00:00";
  const endDate = dateForMinute(date, timezone, event.endMinute - (endsAtMidnight ? 1 : 0));
  const compactDate =
    startDate === endDate
      ? formatDayDate(startDate, timeFormat)
      : t("time.openingRange", {
          start: formatDayDate(startDate, timeFormat),
          end: formatDayDate(endDate, timeFormat),
        });
  const compactPeriod = t("time.openingRange", {
    start: formatMinuteWithDayOffset(date, timezone, event.startMinute, timeFormat),
    end: formatMinuteWithDayOffset(date, timezone, event.endMinute, timeFormat),
  });
  const triggerClassName =
    "absolute inset-0 z-10 rounded-sm bg-transparent outline-none focus-visible:ring-3 focus-visible:ring-inset focus-visible:ring-ring/60";
  const toggleLabel = isExpanded
    ? t("dayTimeline.event.hideDetails", { title: labelledTitle, period: exactPeriod })
    : t("dayTimeline.event.showDetails", { title: labelledTitle, period: exactPeriod });

  // Collapsible has no outside-press dismissal, so a pointer down outside the expanded busy card closes it here.
  React.useEffect(() => {
    if (!isBusy || !isExpanded) return;
    const closeOnOutsidePointer = (pointerEvent: PointerEvent) => {
      if (pointerEvent.target instanceof Node && !timelineEventElement?.contains(pointerEvent.target)) {
        setExpanded(false);
      }
    };
    document.addEventListener("pointerdown", closeOnOutsidePointer);
    return () => document.removeEventListener("pointerdown", closeOnOutsidePointer);
  }, [isBusy, isExpanded, setExpanded, timelineEventElement]);

  const trigger = isBusy ? (
    <CollapsibleTrigger
      ref={triggerRef}
      aria-label={toggleLabel}
      className={triggerClassName}
      onKeyDown={(keyboardEvent) => {
        // Collapsible has no Escape dismissal, so Escape on the trigger closes the expanded card here.
        if (keyboardEvent.key !== "Escape" || !isExpanded) return;
        keyboardEvent.preventDefault();
        setExpanded(false);
        keyboardEvent.currentTarget.focus();
      }}
    />
  ) : (
    <PopoverTrigger
      ref={triggerRef}
      aria-controls={detailsId}
      aria-expanded={isExpanded}
      aria-label={toggleLabel}
      className={triggerClassName}
    />
  );

  const compactCard = (
    <article
      ref={setTimelineEventElement}
      aria-label={accessibleLabel}
      title={instrumentTimezoneDiffers ? undefined : title}
      className={cn(
        "@container/event group flex w-full cursor-pointer flex-col items-stretch justify-start gap-0 overflow-hidden rounded-sm border px-1.5 py-1 text-xs leading-tight shadow-sm",
        timeline ? "absolute inset-y-0 left-0" : "relative min-h-12",
        !isBlockout && !isBusy && "border-blue-700 bg-blue-600 text-white",
        isBlockout && "border-amber-600 bg-amber-100 text-amber-950",
        isBusy && "border-slate-500 bg-slate-200 text-slate-900",
        expandsInPlace && "z-40 h-auto min-h-24 justify-start overflow-visible px-3 py-2 ring-3 ring-ring/40",
        expandsInPlace && timeline && "w-72",
      )}
    >
      <div className="min-w-0 pr-7 @max-[10rem]/event:hidden">
        <span className={cn("flex min-w-0 gap-1", twoLineTitle ? "items-start" : "items-center")}>
          <EventIcon event={event} />
          <span
            title={title}
            className={cn("min-w-0 flex-1 font-semibold", twoLineTitle ? "line-clamp-2 break-words" : "truncate")}
          >
            {title}
          </span>
        </span>
        {event.kind === "booking" && event.privacy === "full" && showBadge ? (
          <UserBadge
            name={bookerName}
            density="compact"
            className="mt-0.5 max-w-full border-current/30 bg-background/90 text-foreground"
          />
        ) : null}
      </div>
      <time
        dateTime={`${startDate}T${formatMinute(date, timezone, event.startMinute)}`}
        title={compactCards ? t("time.dateAndRange", { date: compactDate, period: compactPeriod }) : exactPeriod}
        hidden={expandsInPlace}
        data-event-time
        className="mt-auto min-w-0 font-medium tabular-nums leading-tight"
      >
        {compactCards ? (
          <>
            {startDate !== date || endDate !== date ? (
              <span className="block truncate text-[10px]" data-event-date>
                {compactDate}
              </span>
            ) : null}
            <span className="block truncate text-[11px]" data-event-time-range>
              {compactPeriod}
            </span>
          </>
        ) : (
          <span className="block truncate text-[11px]">{exactPeriod}</span>
        )}
      </time>
      {event.kind === "booking" && event.privacy === "full" ? (
        <span title={bookerName} className="hidden font-semibold @max-[10rem]/event:block">
          {userInitials(bookerName)}
        </span>
      ) : null}
      {event.startInstant ? (
        <BookingInstrumentTimeTooltip
          start={event.startInstant}
          end={event.endInstant}
          displayTimeZone={timezone}
          instrumentTimeZone={event.instrumentTimeZone}
          trigger={trigger}
        />
      ) : (
        trigger
      )}
      <span
        aria-hidden="true"
        className={cn(
          "pointer-events-none absolute top-1 right-1 z-20 flex size-6 items-center justify-center rounded-full border border-current/20 bg-background/90 text-foreground opacity-0 shadow-sm transition-opacity group-hover:opacity-100 group-focus-within:opacity-100",
          !compactCards && "opacity-100",
          isExpanded && "opacity-100",
        )}
        data-event-expand-indicator
      >
        <ChevronRight className={cn("size-3.5 transition-transform", isExpanded && "rotate-90")} />
      </span>
      {isBusy ? (
        <CollapsibleContent id={detailsId} keepMounted className="relative z-20 space-y-1 pt-1">
          <time className="block font-medium">{exactPeriod}</time>
          {isExpanded ? renderEventActions?.(event, exactPeriod, timelineEventElement) : null}
        </CollapsibleContent>
      ) : null}
      {event.startMinute < 0 && <span className="absolute inset-y-0 left-0 w-1 bg-current" aria-hidden="true" />}
      {event.endMinute > zonedDayBounds(date, timezone).elapsedMinutes && (
        <span className="absolute inset-y-0 right-0 w-1 bg-current" aria-hidden="true" />
      )}
    </article>
  );

  if (event.kind === "booking" && event.privacy === "busy") {
    return <Collapsible open={isExpanded} onOpenChange={(open) => setExpanded(open)} render={compactCard} />;
  }

  return (
    <Popover
      open={isExpanded}
      onOpenChange={(nextOpen, eventDetails) => {
        // Pressing or focusing a timeline editor handle, such as a midnight continuation, is not leaving the card;
        // Escape and the close button still close it from there.
        const destination =
          eventDetails.event instanceof FocusEvent ? eventDetails.event.relatedTarget : eventDetails.event.target;
        if (
          !nextOpen &&
          (eventDetails.reason === "outside-press" || eventDetails.reason === "focus-out") &&
          destination instanceof Element &&
          destination.closest("[data-timeline-window-editor]")
        ) {
          eventDetails.cancel();
          return;
        }
        if (!nextOpen) {
          restoreFocusOnCloseRef.current =
            eventDetails.reason === "close-press" ||
            eventDetails.reason === "escape-key" ||
            eventDetails.reason === "trigger-press";
        }
        setExpanded(nextOpen);
      }}
      onOpenChangeComplete={(open) => {
        if (!open && restoreFocusOnCloseRef.current) triggerRef.current?.focus();
      }}
      modal={false}
    >
      {compactCard}
      <PopoverContent
        portalContainer={portalContainer}
        positionerClassName="max-sm:fixed! max-sm:inset-x-0! max-sm:top-auto! max-sm:bottom-0! max-sm:transform-none! max-sm:z-[70]"
        id={detailsId}
        align="start"
        side="bottom"
        sideOffset={8}
        collisionPadding={0}
        collisionBoundary={collisionBoundary ?? undefined}
        sticky
        finalFocus={false}
        className={cn(
          "max-sm:w-screen max-sm:max-h-[90dvh] max-sm:overflow-y-auto max-sm:rounded-b-none w-[min(22rem,var(--available-width))] max-w-none gap-0 overflow-hidden rounded-sm border p-0 shadow-xl ring-4",
          expandedCardClassName,
          isBlockout ? "border-amber-600 ring-amber-500/15" : "border-primary ring-ring/20",
        )}
      >
        <ExpandedEventCard
          date={date}
          timezone={timezone}
          event={event}
          exactPeriod={exactPeriod}
          renderEventActions={renderEventActions}
          renderBlockoutActions={renderBlockoutActions}
          eventAnchor={timelineEventElement}
        />
      </PopoverContent>
    </Popover>
  );
}
