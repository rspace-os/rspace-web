import { Temporal } from "@js-temporal/polyfill";
import { useQuery } from "@tanstack/react-query";
import { chunk, isNil } from "es-toolkit";
import { AlertTriangleIcon, CalendarRangeIcon, RefreshCwIcon, SearchIcon } from "lucide-react";
import { useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { bookingDisplayLocale } from "@/modules/booking/domain/bookingTime";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import { getListBookingConfigurationAuditEventsQueryKey } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import type { CollectionTranslationKey } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { useTableList } from "@/modules/common/table-list/hooks/useTableList";
import { TableList } from "@/modules/common/table-list/TableList";
import { Alert, AlertDescription, AlertTitle } from "@/modules/common/ui/alert";
import { Button } from "@/modules/common/ui/button";
import { InputGroup, InputGroupAddon, InputGroupText } from "@/modules/common/ui/input-group";
import { AuditActionBadge, AuditEventItem, useAuditEventKindLabels } from "./BookableItemAuditEvent";
import {
  AUDIT_ACTIONS,
  type AuditDateError,
  type AuditDateField,
  type AuditDateRange,
  type AuditRow,
  auditPresetRange,
  auditRangeToQuery,
  type BookingAuditAction,
  fetchBookingConfigurationAudit,
  validateAuditDateRange,
} from "./bookableItemAudit";

const PRESET_DAYS = [7, 30, 90] as const;
const AUDIT_PAGE_SIZE = 20;

const auditEventConfig = resolveCollectionConfig<AuditRow>({
  slug: "booking-configuration-audit",
  idField: "rowId",
  labels: {
    singularKey: "booking:bookableItemDetails.audit.singular" satisfies CollectionTranslationKey,
    pluralKey: "booking:bookableItemDetails.audit.plural" satisfies CollectionTranslationKey,
  },
  useAsTitle: "timestamp",
  defaultColumns: ["timestamp", "username", "action", "target", "payload"],
  listSearchableFields: ["username", "fullName", "action", "description", "target", "payload"],
  fields: [
    {
      name: "rowId",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.rowId" satisfies CollectionTranslationKey,
    },
    {
      name: "eventId",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.eventId" satisfies CollectionTranslationKey,
    },
    {
      name: "timestamp",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.timestamp" satisfies CollectionTranslationKey,
    },
    {
      name: "username",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.actor" satisfies CollectionTranslationKey,
    },
    {
      name: "fullName",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.fullName" satisfies CollectionTranslationKey,
    },
    {
      name: "action",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.action" satisfies CollectionTranslationKey,
      list: {
        width: 300,
        minWidth: 220,
        dependencies: ["description"],
        renderCell: ({ row }) => (
          <span>
            <AuditActionBadge row={row} />
            {isNil(row.description) ? null : (
              <span className="mt-2 block whitespace-normal text-muted-foreground">{row.description}</span>
            )}
          </span>
        ),
      },
    },
    {
      name: "description",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.description" satisfies CollectionTranslationKey,
    },
    {
      name: "domain",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.domain" satisfies CollectionTranslationKey,
    },
    { name: "target", type: "text", labelKey: "booking:allBookableItems.fields.id" satisfies CollectionTranslationKey },
    {
      name: "payload",
      type: "text",
      labelKey: "booking:bookableItemDetails.audit.fields.values" satisfies CollectionTranslationKey,
    },
  ],
});

type RequestError = "unavailable" | "generic";

function requestError(error: unknown): RequestError | null {
  if (!(error instanceof ApiV2ProblemError)) return error === null ? null : "generic";
  if (error.status === 503 || error.code === "errors.api.v2.audit.unavailable") return "unavailable";
  return "generic";
}

export function BookableItemAuditLog({ configurationId }: { configurationId: number }) {
  const { t } = useTranslation("booking");

  const [today] = useState(() => Temporal.Now.plainDateISO("UTC"));
  const [draft, setDraft] = useState<AuditDateRange>(() => auditPresetRange(30, today));
  const [applied, setApplied] = useState<AuditDateRange>(draft);
  const [action, setAction] = useState<BookingAuditAction | "">("");
  const [errors, setErrors] = useState<Partial<Record<AuditDateField, AuditDateError>>>({});
  const [page, setPage] = useState(0);

  const fromRef = useRef<HTMLInputElement>(null);
  const toRef = useRef<HTMLInputElement>(null);
  const resultsHeadingRef = useRef<HTMLHeadingElement>(null);
  const bounds = auditRangeToQuery(applied);
  const eventKindLabels = useAuditEventKindLabels();
  const actionLabels: Record<BookingAuditAction, string> = {
    CREATE: eventKindLabels.created,
    WRITE: t("bookableItemDetails.audit.actions.changedOrCancelled"),
    DELETE: t("bookableItemDetails.audit.actions.archivedOrDeleted"),
    RESTORE: eventKindLabels.restored,
  };

  // The table owns the search text; its rows come from the query below, which reads that search.
  const table = useTableList({
    config: auditEventConfig,
    dataSource: { type: "client", rows: [] },
    features: { sorting: false, pagination: false, columns: false },
    reserveEmptyRows: false,
  });
  const search = table.state.filters.search;
  const filtering = table.tableProps.features.filtering;

  // Plain useQuery: the filters and live status stay mounted while results load, and failures show inline.
  const audit = useQuery({
    queryKey: [
      ...getListBookingConfigurationAuditEventsQueryKey(configurationId, {
        ...bounds,
        q: search,
        actions: action === "" ? undefined : [action],
      }),
      "bookableItemAudit",
    ],
    queryFn: ({ signal }) =>
      fetchBookingConfigurationAudit({
        configurationId,
        ...bounds,
        q: search,
        actions: action === "" ? undefined : [action],

        signal,
      }),
    retry: false,
  });
  const errorMessages = {
    unavailable: {
      title: t("bookableItemDetails.audit.unavailable.title"),
      description: t("bookableItemDetails.audit.unavailable.description"),
    },
    generic: {
      title: t("bookableItemDetails.audit.error.title"),
      description: t("bookableItemDetails.audit.error.description"),
    },
  };
  const errorKind = audit.isError ? requestError(audit.error) : null;

  const resetResultSet = () => {
    setPage(0);
    void audit.refetch();
  };

  const selectAction = (value: string) => {
    setAction(AUDIT_ACTIONS.find((candidate) => candidate === value) ?? "");
    setPage(0);
  };

  const apply = (range: AuditDateRange) => {
    const validation = validateAuditDateRange(range);
    setDraft(range);
    if (!validation.valid) {
      setErrors(validation.fields);
      (validation.fields.from ? fromRef : toRef).current?.focus();
      return;
    }
    setErrors({});
    setApplied(range);
    setPage(0);
  };

  const navigate = (nextPage: number) => setPage(nextPage);
  const pages = useMemo(() => chunk(audit.data?.rows ?? [], AUDIT_PAGE_SIZE), [audit.data]);
  const totalPages = Math.max(1, pages.length);

  const activePreset = PRESET_DAYS.find((days) => {
    const range = auditPresetRange(days, today);
    return draft.from === range.from && draft.to === range.to;
  });
  const resultDate = audit.data
    ? audit.data.endExclusive.toZonedDateTimeISO("UTC").subtract({ days: 1 }).toPlainDate().toString()
    : undefined;
  const stableEmpty = resultDate !== undefined && applied.from > resultDate;
  // The daily snapshot ends before today, so a range reaching past it cannot show the newest changes yet.
  const rangeAfterSnapshot = resultDate !== undefined && applied.to > resultDate;
  const formattedResultDate =
    resultDate === undefined
      ? null
      : new Intl.DateTimeFormat(bookingDisplayLocale(), { dateStyle: "medium", timeZone: "UTC" }).format(
          Temporal.PlainDate.from(resultDate).toZonedDateTime("UTC").epochMilliseconds,
        );
  const truncatedText = audit.data?.truncated
    ? t("bookableItemDetails.audit.truncated", {
        limit: audit.data.limit,
      })
    : "";
  const statusText = audit.isPending
    ? t("bookableItemDetails.audit.status.loading")
    : audit.isFetching
      ? t("bookableItemDetails.audit.status.refreshing")
      : audit.isSuccess
        ? audit.data.truncated
          ? t("bookableItemDetails.audit.status.loadedTruncated", {
              page: page + 1,
              totalPages,
              count: audit.data.rows.length,
              date: formattedResultDate,
              limit: audit.data.limit,
            })
          : t("bookableItemDetails.audit.status.loaded", {
              page: page + 1,
              totalPages,
              count: audit.data.rows.length,
              date: formattedResultDate,
            })
        : "";

  const dateError = (field: AuditDateField) => {
    const error = errors[field];
    if (error === undefined) return null;
    const key = {
      required: "bookableItemDetails.audit.validation.required",
      invalid: "bookableItemDetails.audit.validation.invalid",
      inverted: "bookableItemDetails.audit.validation.inverted",
      tooWide: "bookableItemDetails.audit.validation.tooWide",
    } as const;
    return t(key[error]);
  };
  const fromError = dateError("from");
  const toError = dateError("to");

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center gap-2">
        <span className="mr-1 text-sm font-medium">{t("bookableItemDetails.audit.period")}</span>
        {PRESET_DAYS.map((days) => (
          <Button
            key={days}
            type="button"
            size="sm"
            variant={activePreset === days ? "default" : "outline"}
            className={activePreset === days ? "hover:bg-primary" : undefined}
            aria-pressed={activePreset === days}
            onClick={() => apply(auditPresetRange(days, today))}
          >
            {t("bookableItemDetails.audit.lastDays", { count: days })}
          </Button>
        ))}
        <label className="flex items-center gap-2 text-sm font-medium" htmlFor="audit-action-filter">
          {t("bookableItemDetails.audit.fields.action")}
          <select
            id="audit-action-filter"
            className="h-9 rounded-sm border bg-background px-2 text-sm font-normal focus-visible:ring-2 focus-visible:ring-ring"
            value={action}
            onChange={(event) => selectAction(event.currentTarget.value)}
          >
            <option value="">{t("bookableItemDetails.audit.allActions")}</option>
            {AUDIT_ACTIONS.map((auditAction) => (
              <option key={auditAction} value={auditAction}>
                {actionLabels[auditAction]}
              </option>
            ))}
          </select>
        </label>
        <div className="ml-auto flex min-w-0 flex-wrap items-start gap-2">
          <div>
            <InputGroup className="w-auto max-w-full flex-wrap sm:flex-nowrap">
              <InputGroupAddon>
                <CalendarRangeIcon aria-hidden="true" />
              </InputGroupAddon>
              <input
                ref={fromRef}
                aria-label={t("bookableItemDetails.audit.from")}
                aria-invalid={errors.from !== undefined}
                aria-describedby={fromError ? "audit-from-error" : undefined}
                className="h-9 min-w-32 bg-transparent text-sm outline-none"
                type="date"
                value={draft.from}
                onChange={(event) => setDraft({ ...draft, from: event.currentTarget.value })}
              />
              <InputGroupText aria-hidden="true" className="px-2">
                {t("bookableItemDetails.audit.rangeSeparator")}
              </InputGroupText>
              <input
                ref={toRef}
                aria-label={t("bookableItemDetails.audit.to")}
                aria-invalid={errors.to !== undefined}
                aria-describedby={toError ? "audit-to-error" : undefined}
                className="h-9 min-w-32 bg-transparent pr-3 text-sm outline-none"
                type="date"
                value={draft.to}
                onChange={(event) => setDraft({ ...draft, to: event.currentTarget.value })}
              />
            </InputGroup>
            {fromError ? (
              <p id="audit-from-error" className="mt-1 text-sm text-destructive">
                {t("bookableItemDetails.audit.fromError", { message: fromError })}
              </p>
            ) : null}
            {toError ? (
              <p id="audit-to-error" className="mt-1 text-sm text-destructive">
                {t("bookableItemDetails.audit.toError", { message: toError })}
              </p>
            ) : null}
          </div>
          <Button type="button" className="hover:bg-primary" onClick={() => apply(draft)}>
            <SearchIcon aria-hidden="true" />
            {t("bookableItemDetails.audit.apply")}
          </Button>
        </div>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 ref={resultsHeadingRef} tabIndex={-1} className="text-lg font-semibold outline-none">
            {t("bookableItemDetails.audit.plural")}
          </h2>
          {formattedResultDate ? (
            <p className="text-sm text-muted-foreground">
              {t("bookableItemDetails.audit.resultsThrough", {
                date: formattedResultDate,
              })}
            </p>
          ) : null}
        </div>
        <Button type="button" variant="outline" onClick={resetResultSet}>
          <RefreshCwIcon aria-hidden="true" />
          {t("bookableItemDetails.audit.refresh")}
        </Button>
      </div>

      <p role="status" aria-live="polite" className="sr-only">
        {statusText}
      </p>

      {audit.data?.truncated ? <p className="text-sm text-muted-foreground">{truncatedText}</p> : null}

      {errorKind !== null ? (
        <Alert variant="destructive">
          <AlertTriangleIcon aria-hidden="true" />
          <AlertTitle>{errorMessages[errorKind].title}</AlertTitle>
          <AlertDescription>{errorMessages[errorKind].description}</AlertDescription>
        </Alert>
      ) : (
        <TableList
          {...table.tableProps}
          rows={audit.isError ? [] : (pages[page] ?? [])}
          features={{
            ...table.tableProps.features,
            filtering: filtering && {
              ...filtering,
              onChange: (filters) => {
                setPage(0);
                filtering.onChange(filters);
              },
            },
          }}
          clientSide={false}
          status={audit.isPending ? "loading" : audit.isFetching ? "refreshing" : "idle"}
          emptyDescription={
            stableEmpty
              ? t("bookableItemDetails.audit.emptyStable")
              : rangeAfterSnapshot
                ? t("bookableItemDetails.audit.emptyThroughSnapshot", { date: formattedResultDate })
                : t("bookableItemDetails.audit.empty")
          }
          variant="transparent"
          hideHeader
          hideFilterPanel
          renderRows={(rows) => (
            <ol className="space-y-3 py-3">
              {rows.map((row) => (
                <AuditEventItem key={row.rowId} row={row} />
              ))}
            </ol>
          )}
        />
      )}

      {audit.isSuccess && totalPages > 1 ? (
        <nav aria-label={t("bookableItemDetails.audit.pagination")} className="flex flex-wrap items-center gap-3">
          <Button
            type="button"
            variant="outline"
            className="transition-colors"
            disabled={page === 0}
            aria-label={t("bookableItemDetails.audit.previousPage", {
              page,
            })}
            onClick={() => navigate(page - 1)}
          >
            {t("bookableItemDetails.audit.previous")}
          </Button>
          <span className="min-w-32 flex-1 text-center text-sm">
            {t("bookableItemDetails.audit.page", { page: page + 1, totalPages })}
          </span>
          <Button
            type="button"
            variant="outline"
            className="transition-colors"
            disabled={page + 1 >= totalPages}
            aria-label={t("bookableItemDetails.audit.nextPage", {
              page: page + 2,
            })}
            onClick={() => navigate(page + 1)}
          >
            {t("bookableItemDetails.audit.next")}
          </Button>
        </nav>
      ) : null}
    </div>
  );
}
