import { FlexRender, type Header } from "@tanstack/react-table";
import { clamp } from "es-toolkit";
import type { Namespace } from "i18next";
import { ArrowDownIcon, ArrowUpDownIcon, ArrowUpIcon, CircleHelpIcon } from "lucide-react";
import type { AriaAttributes, ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { collectionText } from "@/modules/common/collection/config";
import { useFieldLabels } from "@/modules/common/collection/useFieldLabels";
import { TableHead } from "@/modules/common/ui/table";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/modules/common/ui/tooltip";
import { cn } from "@/modules/common/utils/cn";
import { selectionColumnId, type tableListFeatures } from "../utils/features";

function SortIcon({ direction }: { direction: false | "asc" | "desc" }) {
  if (direction === "asc") return <ArrowUpIcon aria-hidden="true" className="size-3.5" />;
  if (direction === "desc") return <ArrowDownIcon aria-hidden="true" className="size-3.5" />;
  return <ArrowUpDownIcon aria-hidden="true" className="size-3.5 opacity-45" />;
}

const ariaSortByDirection = { asc: "ascending", desc: "descending" } as const satisfies Record<
  "asc" | "desc",
  AriaAttributes["aria-sort"]
>;

function ariaSortFor(canSort: boolean, direction: false | "asc" | "desc"): AriaAttributes["aria-sort"] {
  if (!canSort) return undefined;
  return direction ? ariaSortByDirection[direction] : "none";
}

/** A sortable, resizable column header, or the select-all control for the selection column. */
export function TableListHeaderCell<TDocument extends Record<string, unknown>>({
  header,
  pinActions,
  resizeId,
  resizeOffset,
  selectAllControl,
  onResize,
  onResizeStart,
  onReset,
}: {
  header: Header<typeof tableListFeatures, TDocument, unknown>;
  pinActions: boolean;
  resizeId: string;
  resizeOffset: number;
  selectAllControl: ReactNode;
  onReset: (columnId: string) => void;
  onResizeStart: (element: HTMLElement) => boolean;
  onResize: (columnId: string, size: number) => void;
}) {
  const { t } = useTranslation<Namespace>("common");
  const keyText = collectionText(t);
  const { fieldLabel } = useFieldLabels();
  const direction = header.column.getIsSorted();
  const meta = header.column.columnDef.meta;
  const label = meta ? fieldLabel(meta) : header.column.id;
  const description = meta?.description ?? (meta?.descriptionKey ? keyText(meta.descriptionKey) : null);
  const headerLabelId = `${resizeId}-${header.id}-label`;

  const renderLabel = (): ReactNode => {
    if (header.column.id === selectionColumnId && selectAllControl) {
      return <span id={headerLabelId}>{selectAllControl}</span>;
    }
    if (header.column.getCanSort()) {
      return (
        <button
          type="button"
          aria-label={t("tableList.actions.sortBy", { column: label })}
          className="flex min-w-0 items-center gap-1 rounded-sm hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
          onClick={header.column.getToggleSortingHandler()}
        >
          <span id={headerLabelId} className="min-w-0 overflow-hidden text-ellipsis">
            <FlexRender header={header} />
          </span>
          <SortIcon direction={direction} />
        </button>
      );
    }
    return (
      <span id={headerLabelId} className="min-w-0 overflow-hidden text-ellipsis">
        <FlexRender header={header} />
      </span>
    );
  };

  return (
    <TableHead
      scope="col"
      data-column-id={header.column.id}
      aria-labelledby={headerLabelId}
      aria-sort={ariaSortFor(header.column.getCanSort(), direction)}
      className={cn(
        "relative h-9 bg-muted/35 pr-4 text-xs",
        header.column.id === "actions" &&
          pinActions &&
          "sticky right-0 z-10 bg-[color-mix(in_oklab,var(--color-muted)_35%,var(--color-background))]",
      )}
    >
      <div className="flex min-w-0 items-center gap-1.5 overflow-hidden">
        {renderLabel()}
        {description ? (
          <Tooltip>
            <TooltipTrigger
              render={
                <button
                  type="button"
                  aria-label={t("tableList.tooltip", { column: label })}
                  className="rounded-sm text-muted-foreground focus-visible:ring-2 focus-visible:ring-ring"
                />
              }
            >
              <CircleHelpIcon aria-hidden="true" className="size-3" />
            </TooltipTrigger>
            <TooltipContent side="bottom" align="start" className="rounded-sm">
              {description}
            </TooltipContent>
          </Tooltip>
        ) : null}
      </div>
      {header.column.id !== selectionColumnId && header.column.getCanResize() ? (
        <button
          type="button"
          // A named label, not aria-labelledby on its own child: axe's button-name check on that crashed Firefox's page
          // (Playwright 1.65) after the responsive table switched views.
          aria-label={t("tableList.actions.resizeColumn", { column: label })}
          className="group absolute inset-y-0 right-0 z-10 w-2 cursor-col-resize touch-none select-none focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
          onMouseDown={(event) => {
            if (!onResizeStart(event.currentTarget)) return;
            header.getResizeHandler()(event);
          }}
          onTouchStart={(event) => {
            if (!onResizeStart(event.currentTarget)) return;
            header.getResizeHandler()(event);
          }}
          onDoubleClick={() => onReset(header.column.id)}
          onKeyDown={(event) => {
            if (event.key === "Enter" || event.key === " ") {
              event.preventDefault();
              onReset(header.column.id);
              return;
            }
            if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
            event.preventDefault();
            if (!onResizeStart(event.currentTarget)) return;
            const minimum = header.column.columnDef.minSize ?? 20;
            const maximum = header.column.columnDef.maxSize ?? Number.MAX_SAFE_INTEGER;
            const delta = event.key === "ArrowLeft" ? -16 : 16;
            const size = clamp(header.column.getSize() + delta, minimum, maximum);
            onResize(header.column.id, size);
          }}
        >
          <span
            aria-hidden="true"
            data-active={header.column.getIsResizing()}
            className="mx-auto block h-full w-px bg-border group-hover:bg-primary group-focus-visible:bg-primary data-[active=true]:bg-primary"
            style={{ transform: `translateX(${resizeOffset}px)` }}
          />
        </button>
      ) : null}
    </TableHead>
  );
}
