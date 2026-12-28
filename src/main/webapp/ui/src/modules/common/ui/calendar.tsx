import { ChevronDownIcon, ChevronLeftIcon, ChevronRightIcon } from "lucide-react";
import * as React from "react";
import {
  type CustomComponents,
  DateLib,
  type DateLibOptions,
  type DayButton,
  DayPicker,
  getDefaultClassNames,
  type Locale,
  useDayPicker,
} from "react-day-picker";
import { useTranslation } from "react-i18next";

import { firstDayOfWeek } from "@/modules/common/i18n/localeFormat";
import { Button, buttonVariants } from "@/modules/common/ui/button";
import { cn } from "@/modules/common/utils/cn";

function Calendar({
  className,
  classNames,
  showOutsideDays = true,
  captionLayout = "label",
  buttonVariant = "ghost",
  locale,
  weekStartsOn,
  labels,
  formatters,
  components,
  ...props
}: React.ComponentProps<typeof DayPicker> & {
  buttonVariant?: React.ComponentProps<typeof Button>["variant"];
}) {
  const { t, i18n } = useTranslation("common");
  const language = i18n.resolvedLanguage ?? i18n.language;
  // Without a supplied date-fns locale, words come from Intl in the UI language instead of date-fns' English default.
  const intl = (date: Date, options: Intl.DateTimeFormatOptions) =>
    new Intl.DateTimeFormat(language, { ...options, timeZone: props.timeZone }).format(date);
  const fullDate = (date: Date, options?: DateLibOptions, dateLib?: DateLib) =>
    locale ? (dateLib ?? new DateLib(options)).format(date, "PPPP") : intl(date, { dateStyle: "full" });
  const dateLabel = (date: string, today = false, selected = false) =>
    t("calendar.day", {
      date,
      today: today ? "yes" : "no",
      selected: selected ? "yes" : "no",
    });
  const defaultClassNames = getDefaultClassNames();

  return (
    <DayPicker
      showOutsideDays={showOutsideDays}
      className={cn(
        "group/calendar bg-background p-3 [--cell-radius:var(--radius-sm)] [--cell-size:--spacing(8)] in-data-[slot=card-content]:bg-transparent in-data-[slot=popover-content]:bg-transparent",
        String.raw`rtl:**:[.rdp-button\_next>svg]:rotate-180`,
        String.raw`rtl:**:[.rdp-button\_previous>svg]:rotate-180`,
        className,
      )}
      captionLayout={captionLayout}
      locale={locale}
      // The week start is a regional convention, like the clock, so it follows the browser region.
      weekStartsOn={
        weekStartsOn ??
        (locale
          ? undefined
          : ((firstDayOfWeek(new Intl.DateTimeFormat().resolvedOptions().locale) % 7) as 0 | 1 | 2 | 3 | 4 | 5 | 6))
      }
      labels={{
        labelNext: () => t("calendar.nextMonth"),
        labelPrevious: () => t("calendar.previousMonth"),
        // i18next rejects empty catalog entries, but DayPicker's default navigation label is empty.
        labelNav: () =>
          i18n.getResource(language, "common", "calendar.navigation") === "" ? "" : t("calendar.navigation"),
        labelMonthDropdown: () => t("calendar.chooseMonth"),
        labelYearDropdown: () => t("calendar.chooseYear"),
        labelWeekNumber: (week) => t("calendar.weekNumber", { week }),
        labelWeekNumberHeader: () => t("calendar.weekNumberHeader"),
        labelDayButton: (date, modifiers, options, dateLib) =>
          dateLabel(fullDate(date, options, dateLib), modifiers.today, modifiers.selected),
        labelGridcell: (date, modifiers, options, dateLib) =>
          dateLabel(fullDate(date, options, dateLib), modifiers?.today),
        ...(locale
          ? {}
          : {
              labelGrid: (date: Date) => intl(date, { month: "long", year: "numeric" }),
              labelWeekday: (date: Date) => intl(date, { weekday: "long" }),
            }),
        ...labels,
      }}
      formatters={{
        formatMonthDropdown: (date) => intl(date, { month: "short" }),
        formatDay: (date) => intl(date, { day: "numeric" }),
        ...(locale
          ? {}
          : {
              formatCaption: (date: Date) => intl(date, { month: "long", year: "numeric" }),
              formatWeekdayName: (date: Date) => intl(date, { weekday: "short" }),
            }),
        ...formatters,
      }}
      classNames={{
        root: cn("w-fit", defaultClassNames.root),
        months: cn("relative flex flex-col gap-4 md:flex-row", defaultClassNames.months),
        month: cn("flex w-full flex-col gap-4", defaultClassNames.month),
        nav: cn("absolute inset-x-0 top-0 flex w-full items-center justify-between gap-1", defaultClassNames.nav),
        button_previous: cn(
          buttonVariants({ variant: buttonVariant }),
          "size-(--cell-size) p-0 select-none aria-disabled:opacity-50",
          defaultClassNames.button_previous,
        ),
        button_next: cn(
          buttonVariants({ variant: buttonVariant }),
          "size-(--cell-size) p-0 select-none aria-disabled:opacity-50",
          defaultClassNames.button_next,
        ),
        month_caption: cn(
          "flex h-(--cell-size) w-full items-center justify-center px-(--cell-size)",
          defaultClassNames.month_caption,
        ),
        dropdowns: cn(
          "flex h-(--cell-size) w-full items-center justify-center gap-1.5 text-sm font-medium",
          defaultClassNames.dropdowns,
        ),
        dropdown_root: cn(
          "cn-calendar-dropdown-root relative rounded-(--cell-radius)",
          defaultClassNames.dropdown_root,
        ),
        dropdown: cn("absolute inset-0 bg-popover opacity-0", defaultClassNames.dropdown),
        caption_label: cn(
          "font-medium select-none",
          captionLayout === "label"
            ? "cn-calendar-caption text-sm"
            : "cn-calendar-caption-label flex items-center gap-1 rounded-(--cell-radius) text-sm [&>svg]:size-3.5 [&>svg]:text-muted-foreground",
          defaultClassNames.caption_label,
        ),
        month_grid: cn("w-full border-collapse", defaultClassNames.month_grid),
        weekdays: cn("flex", defaultClassNames.weekdays),
        weekday: cn(
          "flex-1 rounded-(--cell-radius) text-[0.8rem] font-normal text-muted-foreground select-none",
          defaultClassNames.weekday,
        ),
        week: cn("mt-2 flex w-full", defaultClassNames.week),
        week_number_header: cn("w-(--cell-size) select-none", defaultClassNames.week_number_header),
        week_number: cn("text-[0.8rem] text-muted-foreground select-none", defaultClassNames.week_number),
        day: cn(
          "group/day relative aspect-square h-full w-full rounded-(--cell-radius) p-0 text-center select-none [&:last-child[data-selected=true]_button]:rounded-r-(--cell-radius)",
          props.showWeekNumber
            ? "[&:nth-child(2)[data-selected=true]_button]:rounded-l-(--cell-radius)"
            : "[&:first-child[data-selected=true]_button]:rounded-l-(--cell-radius)",
          defaultClassNames.day,
        ),
        range_start: cn(
          "relative isolate z-0 rounded-l-(--cell-radius) bg-muted after:absolute after:inset-y-0 after:right-0 after:w-4 after:bg-muted",
          defaultClassNames.range_start,
        ),
        range_middle: cn("rounded-none", defaultClassNames.range_middle),
        range_end: cn(
          "relative isolate z-0 rounded-r-(--cell-radius) bg-muted after:absolute after:inset-y-0 after:left-0 after:w-4 after:bg-muted",
          defaultClassNames.range_end,
        ),
        today: cn(
          "rounded-(--cell-radius) bg-muted text-foreground data-[selected=true]:rounded-none",
          defaultClassNames.today,
        ),
        outside: cn("text-muted-foreground aria-selected:text-muted-foreground", defaultClassNames.outside),
        disabled: cn("text-muted-foreground opacity-50", defaultClassNames.disabled),
        hidden: cn("invisible", defaultClassNames.hidden),
        ...classNames,
      }}
      components={{
        ...calendarComponents,
        ...components,
      }}
      {...props}
    />
  );
}

function LocalizedDayButton(props: React.ComponentProps<typeof DayButton>) {
  const { dayPickerProps } = useDayPicker();
  return <CalendarDayButton locale={dayPickerProps.locale} {...props} />;
}

// Defined once: DayPicker remounts an override whose identity changes, which drops keyboard focus.
const calendarComponents: Partial<CustomComponents> = {
  Root: ({ className, rootRef, ...rootProps }) => (
    <div data-slot="calendar" ref={rootRef} className={cn(className)} {...rootProps} />
  ),
  Chevron: ({ className, orientation, ...chevronProps }) => {
    const iconClassName = cn(orientation === "down" ? "size-4" : "cn-rtl-flip size-4", className);
    if (orientation === "left") return <ChevronLeftIcon className={iconClassName} {...chevronProps} />;
    if (orientation === "right") return <ChevronRightIcon className={iconClassName} {...chevronProps} />;
    return <ChevronDownIcon className={iconClassName} {...chevronProps} />;
  },
  DayButton: LocalizedDayButton,
  WeekNumber: ({ children, ...weekNumberProps }) => (
    <td {...weekNumberProps}>
      <div className="flex size-(--cell-size) items-center justify-center text-center">{children}</div>
    </td>
  ),
};

function CalendarDayButton({
  className,
  day,
  modifiers,
  locale,
  ...props
}: React.ComponentProps<typeof DayButton> & { locale?: Partial<Locale> }) {
  const defaultClassNames = getDefaultClassNames();
  const ref = React.useRef<HTMLButtonElement>(null);

  React.useEffect(() => {
    if (modifiers.focused) ref.current?.focus();
  }, [modifiers.focused]);

  return (
    <Button
      ref={ref}
      variant="ghost"
      size="icon"
      data-day={day.date.toLocaleDateString(locale?.code)}
      data-selected-single={
        modifiers.selected && !modifiers.range_start && !modifiers.range_end && !modifiers.range_middle
      }
      data-range-start={modifiers.range_start}
      data-range-end={modifiers.range_end}
      data-range-middle={modifiers.range_middle}
      className={cn(
        "relative isolate z-10 flex aspect-square size-auto w-full min-w-(--cell-size) flex-col gap-1 border-0 font-normal leading-none group-data-[focused=true]/day:relative group-data-[focused=true]/day:z-10 group-data-[focused=true]/day:border-ring group-data-[focused=true]/day:ring-[3px] group-data-[focused=true]/day:ring-ring/50 data-[range-end=true]:rounded-(--cell-radius) data-[range-end=true]:rounded-r-(--cell-radius) data-[range-end=true]:bg-primary data-[range-end=true]:text-primary-foreground data-[range-middle=true]:rounded-none data-[range-middle=true]:bg-muted data-[range-middle=true]:text-foreground data-[range-start=true]:rounded-(--cell-radius) data-[range-start=true]:rounded-l-(--cell-radius) data-[range-start=true]:bg-primary data-[range-start=true]:text-primary-foreground data-[selected-single=true]:bg-primary data-[selected-single=true]:text-primary-foreground dark:hover:text-foreground [&>span]:text-xs [&>span]:opacity-70",
        defaultClassNames.day,
        className,
      )}
      {...props}
    />
  );
}

export { Calendar, CalendarDayButton };
