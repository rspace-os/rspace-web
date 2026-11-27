import { Form, isDirty, useField, useForm } from "@formisch/react";
import type { QueryClient } from "@tanstack/react-query";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link, type ShouldBlockFn, useNavigate } from "@tanstack/react-router";
import { pick } from "es-toolkit";
import { useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import { SchedulingSettingsFields } from "@/modules/booking/configuration/SchedulingSettingsFields";
import {
  type BookingSettings,
  SchedulingSettingsSchema,
  schedulingSettingsEntries,
  schedulingSettingsFieldNames,
} from "@/modules/booking/configuration/schedulingSettingsSchema";
import { bookingTimeZoneOptions } from "@/modules/booking/domain/bookingDisplayPreferences";
import { useBookingNotices } from "@/modules/booking/feedback/BookingNotices";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  getCountBookingCatalogueAvailabilityQueryKey,
  getSearchBookingCatalogueLocationsQueryKey,
  getSearchBookingCatalogueQueryKey,
  getSearchCalendarCatalogueQueryKey,
} from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import { getSearchBookingConfigurationTargetsQueryKey } from "@/modules/common/api/v2/generated/booking-configuration-targets/booking-configuration-targets";
import {
  invalidateListBookingConfigurations,
  useCreateBookingConfiguration,
} from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import type { BookingConfigurationsCreate } from "@/modules/common/api/v2/generated/models/bookingConfigurationsCreate";
import {
  BookingConfigurationsCreateSchema,
  BookingConfigurationTargetSchema,
} from "@/modules/common/api/v2/generated/valibot/schemas";
import { withoutDecoding } from "@/modules/common/api/v2/withDecoded";
import { RenderFields } from "@/modules/common/collection-form/RenderFields";
import { lazyT } from "@/modules/common/i18n/lazyT";
import { useDirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { parseOrThrow } from "@/modules/common/queries/parseOrThrow";
import type { RelationshipSource } from "@/modules/common/relationship-picker/sources";
import type { RelationshipOption } from "@/modules/common/relationship-picker/types";
import { Button, buttonVariants } from "@/modules/common/ui/button";
import { Separator } from "@/modules/common/ui/separator";
import { Heading } from "@/modules/common/ui/typography";
import { instrumentRelationshipOption } from "@/modules/inventory/instrumentRelationshipSource";
import { bookingConfigurationFields } from "./bookingConfiguration";
import { MINIMUM_TARGET_QUERY_LENGTH, searchBookingTargets } from "./bookingConfigurationApi";
import { addBookableItemSearch } from "./search";

const createBookableItemFormSchema = v.intersect([
  v.object({
    ...BookingConfigurationsCreateSchema.entries,
    // Clearing the target writes undefined; this reports it with a translated message.
    target: v.nonOptional(
      v.optional(BookingConfigurationsCreateSchema.entries.target),
      lazyT("booking:bookableItems.targetSearch.required"),
    ),
    enabled: v.boolean(),
    ...schedulingSettingsEntries,
  }),
  SchedulingSettingsSchema,
]);

const TARGET_CONFLICT = "errors.booking.configuration.target.conflict";
const detailFields = bookingConfigurationFields.filter((field) => field.name !== "target");

// The JVM institution zone may be an alias (e.g. Etc/UTC) missing from Intl's canonical list.
function withInstitutionTimeZone(institutionTimezone: string) {
  return detailFields.map((field) =>
    field.name === "timezone" && field.type === "select"
      ? { ...field, options: bookingTimeZoneOptions(institutionTimezone) }
      : field,
  );
}

const bookingConfigurationTargetSource: RelationshipSource = {
  id: "booking-configuration-targets",
  globalIdPrefix: "IN",
  browsable: true,
  minimumSearchLength: MINIMUM_TARGET_QUERY_LENGTH,
  searchDebounceMs: 250,
  search: (term, signal) => searchBookingTargets(term, signal),
  batchSize: 1,
  resolveMany: async (values, signal) =>
    Object.fromEntries(
      await Promise.all(
        values.map(async (value) => {
          const targets = await searchBookingTargets(value, signal);
          return [value, targets.find((target) => target.globalId?.toUpperCase() === value.toUpperCase()) ?? null];
        }),
      ),
    ),
  ownsValue: (value) => /^IN\d+$/i.test(value.trim()),
  toOption: (document, context) => {
    const instrument = parseOrThrow(withoutDecoding(BookingConfigurationTargetSchema), document);
    if (
      instrument.globalId === undefined ||
      instrument.name === undefined ||
      instrument.id === undefined ||
      instrument.deleted !== false
    )
      throw new Error("Booking target identity is missing");
    return instrumentRelationshipOption(instrument, context);
  },
};

const targetSources = { instruments: bookingConfigurationTargetSource };

function TargetUnavailableAlert({ targetId, conflicted }: { targetId: number | undefined; conflicted: boolean }) {
  const { t } = useTranslation("booking");
  if (targetId === undefined || !conflicted) return null;
  return (
    <p role="alert" className="text-sm text-destructive">
      {t("bookableItems.availability.alreadyConfigured")}{" "}
      <Link
        to="/booking/bookable-items/$globalId/{-$tab}"
        params={{ globalId: `IN${targetId}`, tab: undefined }}
        className="underline"
      >
        {t("bookableItems.availability.viewExisting")}
      </Link>
    </p>
  );
}

const leavesBookableItemForm = ({ current, next }: Parameters<ShouldBlockFn>[0]) =>
  current.pathname !== next.pathname ||
  (current.routeId === "/booking/bookable-items/add/" &&
    next.routeId === "/booking/bookable-items/add/" &&
    addBookableItemSearch(current.search).target !== addBookableItemSearch(next.search).target);

export function AddBookableItemForm({
  defaults,

  initialTargetId,
}: {
  defaults: BookingSettings;

  initialTargetId?: number;
}) {
  const { t } = useTranslation("booking");
  const queryClient = useQueryClient();
  const notices = useBookingNotices();
  const navigate = useNavigate({ from: "/booking/bookable-items/add/" });
  const form = useForm({
    schema: createBookableItemFormSchema,
    initialInput: {
      ...(initialTargetId === undefined ? {} : { target: { relationTo: "instruments", value: initialTargetId } }),
      enabled: true,
      timezone: defaults.institutionTimezone,
      ...pick(defaults, schedulingSettingsFieldNames),
    },
  });
  // The create response names no target, so the success notice uses the label of the option picked.
  const [selectedTargetName, setSelectedTargetName] = useState<string>();
  const { fields, targetFields } = useMemo(
    () => ({
      fields: withInstitutionTimeZone(defaults.institutionTimezone),
      targetFields: bookingConfigurationFields.flatMap((field) =>
        field.name === "target" && field.type === "relationship"
          ? [
              {
                ...field,
                required: true,
                labelKey: "booking:bookableItems.targetSearch.label" as const,
                form: {
                  browseEmptyMessageKey: "booking:bookableItems.targetSearch.noEligible" as const,
                  onOptionChange: (option: RelationshipOption | null) => setSelectedTargetName(option?.label),
                },
              },
            ]
          : [],
      ),
    }),
    [defaults.institutionTimezone],
  );
  const targetField = useField(form, { path: ["target"] });
  const selectedTargetId = targetField.input?.value;
  const createOperation = useCreateBookingConfiguration();
  const createMutation = useMutation({
    mutationFn: (input: BookingConfigurationsCreate) => createOperation.mutateAsync({ data: input }),
    onSuccess: async (created, input) => {
      const globalId = created?.target?.globalId ?? `IN${input.target.value}`;
      notices.notify("bookable-items", {
        id: `bookable-item-${globalId}`,
        tone: "success",
        message: t("bookableItems.feedback.added", {
          item: selectedTargetName ?? globalId,
        }),
        actions: (
          <>
            <Link
              to="/booking/bookable-items/$globalId/{-$tab}"
              params={{ globalId, tab: undefined }}
              className={buttonVariants({ variant: "outline", size: "sm" })}
            >
              {t("bookableItems.feedback.viewDetails")}
            </Link>
            {input.enabled ? (
              <Link
                to="/booking/calendar"
                search={{ target: globalId }}
                className={buttonVariants({ variant: "outline", size: "sm" })}
              >
                {t("bookableItems.feedback.viewCalendar")}
              </Link>
            ) : null}
          </>
        ),
      });

      // The new configuration is readable, and its instrument is no longer an eligible target.
      await Promise.all([
        invalidateListBookingConfigurations(queryClient, undefined, { cancelRefetch: false }),
        joinBookingCatalogueRefresh(queryClient),
        queryClient.invalidateQueries({ queryKey: getSearchBookingConfigurationTargetsQueryKey() }),
      ]);
      if (!release()) void navigate({ to: "/booking/all-items" });
    },
    onError: async (error) => {
      if (error instanceof ApiV2ProblemError && error.code === TARGET_CONFLICT) {
        await queryClient.invalidateQueries({ queryKey: getSearchBookingConfigurationTargetsQueryKey() });
      }
    },
  });
  const { release } = useDirtyNavigationGuard({
    dirty: isDirty(form) && !createMutation.isSuccess,
    pending: createMutation.isPending,
    shouldBlockNavigation: leavesBookableItemForm,
  });
  const formDisabled = createMutation.isPending || createMutation.isSuccess;
  const failedForSelectedTarget = createMutation.variables?.target.value === selectedTargetId;
  const conflict =
    createMutation.error instanceof ApiV2ProblemError &&
    createMutation.error.code === TARGET_CONFLICT &&
    failedForSelectedTarget
      ? createMutation.error
      : null;
  const canComplete = selectedTargetId !== undefined && conflict === null;
  const createFailed = createMutation.isError && failedForSelectedTarget && conflict === null;

  return (
    <main className="p-4 sm:p-8">
      <Heading level={3} as="h1" className="mb-5">
        {t("bookableItems.addTitle")}
      </Heading>
      <Separator className="mb-8 h-px bg-gray-300" />
      <Form
        of={form}
        className="max-w-2xl space-y-8"
        onSubmit={async (input) => {
          if (!formDisabled) await createMutation.mutateAsync(input);
        }}
      >
        <RenderFields fields={targetFields} form={form} relationshipSources={targetSources} disabled={formDisabled} />
        <TargetUnavailableAlert targetId={selectedTargetId} conflicted={conflict !== null} />
        {canComplete ? (
          <>
            <RenderFields fields={fields} form={form} disabled={formDisabled} />
            <SchedulingSettingsFields form={form} disabled={formDisabled} />
            {createFailed ? (
              <p role="alert" className="text-sm text-destructive">
                {t("bookableItems.addError")}
              </p>
            ) : null}
            <Button type="submit" className="rounded-sm" disabled={formDisabled} aria-busy={createMutation.isPending}>
              {t("bookableItems.actions.submit")}
            </Button>
          </>
        ) : null}
      </Form>
    </main>
  );
}

function joinBookingCatalogueRefresh(queryClient: QueryClient) {
  return Promise.all(
    [
      getSearchBookingCatalogueQueryKey(),
      getSearchBookingCatalogueLocationsQueryKey(),
      getSearchCalendarCatalogueQueryKey(),
      getCountBookingCatalogueAvailabilityQueryKey(),
    ].map((queryKey) => queryClient.invalidateQueries({ queryKey }, { cancelRefetch: false })),
  );
}
