import { Link } from "@tanstack/react-router";
import { ChevronRightIcon } from "lucide-react";
import { cloneElement } from "react";
import { useTranslation } from "react-i18next";
import { BookableItemName } from "@/modules/booking/components/BookableItemName";
import {
  BookingInstrumentTimeTooltip,
  type BookingInstrumentTimeTooltipProps,
} from "@/modules/booking/components/BookingInstrumentTimeTooltip";
import { buttonVariants } from "@/modules/common/ui/button";
import { InventoryItem, InventoryLocationLink } from "@/modules/common/ui/inventory-item";
import { cn } from "@/modules/common/utils/cn";
import { BookingDetailRows } from "./BookingDetailRows";
import { BookingKindIcon } from "./BookingKindIcon";

export type BookingSummaryItem = {
  name: string;
  globalId: string;
  location?: { name: string; globalId: string };
};

export type BookingSummaryAccordionProps = {
  accordionName: string;
  heading: string;
  summaryLabel?: string;
  period: string;
  periodTooltip?: Omit<BookingInstrumentTimeTooltipProps, "children" | "trigger">;
  purpose: string | null;
  maintenance?: boolean;
  item?: BookingSummaryItem;
  canViewConfiguration?: boolean;
  actor?: string | null;
  detailsBookingId?: number;
};

export function BookingSummaryAccordion({
  accordionName,
  heading,
  summaryLabel,
  period,
  periodTooltip,
  purpose,
  maintenance = false,
  item,
  canViewConfiguration = false,
  actor,
  detailsBookingId,
}: BookingSummaryAccordionProps) {
  const { t } = useTranslation("booking");
  const summaryTrigger = (
    <summary
      aria-label={t("dayTimeline.event.showDetails", { title: heading, period })}
      className="flex min-w-0 cursor-pointer list-none items-center gap-2 px-2 py-1.5 outline-none focus-visible:ring-3 focus-visible:ring-inset focus-visible:ring-ring/50 [&::-webkit-details-marker]:hidden"
    />
  );
  const summaryContent = (
    <>
      <BookingKindIcon maintenance={maintenance} />
      <span className="min-w-0 flex-1">
        <span className="block truncate text-xs font-medium">{summaryLabel ?? heading}</span>{" "}
        <span className="block truncate text-[11px] text-muted-foreground">{period}</span>
      </span>
      <ChevronRightIcon
        className="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-90"
        aria-hidden="true"
      />
    </>
  );
  const summary = periodTooltip ? (
    <BookingInstrumentTimeTooltip {...periodTooltip} trigger={summaryTrigger}>
      {summaryContent}
    </BookingInstrumentTimeTooltip>
  ) : (
    cloneElement(summaryTrigger, undefined, summaryContent)
  );

  return (
    <li className="min-w-0 overflow-hidden rounded-sm border bg-background">
      <details name={accordionName} className="group">
        {summary}
        <div className="border-border border-t">
          <dl className="divide-y divide-border px-2 text-sm">
            {item ? (
              <div className="py-2">
                <dt className="sr-only">{t("dayTimeline.expanded.item")}</dt>
                <dd>
                  <InventoryItem
                    name={
                      canViewConfiguration ? <BookableItemName name={item.name} globalId={item.globalId} /> : item.name
                    }
                    globalId={item.globalId}
                    href={canViewConfiguration ? `/globalId/${item.globalId}` : undefined}
                    idLinkLabel={
                      canViewConfiguration ? t("dayTimeline.expanded.openItem", { globalId: item.globalId }) : undefined
                    }
                    idPlacement="title"
                    className="p-0"
                  >
                    {item.location ? (
                      <InventoryLocationLink name={item.location.name} globalId={item.location.globalId} />
                    ) : null}
                  </InventoryItem>
                </dd>
              </div>
            ) : null}
            <BookingDetailRows
              actor={actor}
              showActor={Boolean(actor)}
              actorLabel={maintenance ? t("dayTimeline.expanded.createdBy") : t("dayTimeline.expanded.bookedBy")}
              detailsLabel={maintenance ? t("dayTimeline.expanded.notes") : t("dayTimeline.expanded.purpose")}
              details={purpose ?? t("bookings.details.noneProvided")}
              rowClassName="grid grid-cols-[4.5rem_1fr] gap-2 py-2"
            />
          </dl>
          {detailsBookingId !== undefined ? (
            <Link
              to="/booking/calendar/bookings/$id"
              params={{ id: String(detailsBookingId) }}
              className={cn(
                buttonVariants({ variant: "link", size: "xs" }),
                "h-auto w-full rounded-none border-t-border py-2",
              )}
            >
              {t("availabilityBar.slice.details")}
            </Link>
          ) : null}
        </div>
      </details>
    </li>
  );
}
