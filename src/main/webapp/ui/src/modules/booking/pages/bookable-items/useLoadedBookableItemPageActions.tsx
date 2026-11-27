import type { QueryClient } from "@tanstack/react-query";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link, type ShouldBlockFn, useNavigate, useSearch } from "@tanstack/react-router";
import { type RefObject, useCallback, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { useBookingLocalNotices, useBookingNotices } from "@/modules/booking/feedback/BookingNotices";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  getCountBookingCatalogueAvailabilityQueryKey,
  getSearchBookingCatalogueLocationsQueryKey,
  getSearchBookingCatalogueQueryKey,
  getSearchCalendarCatalogueQueryKey,
} from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import { getSearchBookingConfigurationTargetsQueryKey } from "@/modules/common/api/v2/generated/booking-configuration-targets/booking-configuration-targets";
import {
  invalidateGetBookingCalendarSubscription,
  invalidateListBookingConfigurations,
  useDeleteBookingConfiguration,
  useLeaveBookingConfigurationAccess,
  useUpdateBookingConfiguration,
} from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import { invalidateListBookings } from "@/modules/common/api/v2/generated/bookings/bookings";
import type { BookingConfigurationsUpdate } from "@/modules/common/api/v2/generated/models/bookingConfigurationsUpdate";
import type { ListBookingConfigurations200 } from "@/modules/common/api/v2/generated/models/listBookingConfigurations200";
import { useDirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { buttonVariants } from "@/modules/common/ui/button";
import type { BookingConfigurationLifecycleAction } from "./BookingConfigurationActionsMenu";
import type { BookingConfiguration } from "./bookingConfiguration";
import { bookingConfigurationTargetQuery } from "./bookingConfigurationApi";
import { bookableItemSearch } from "./search";

const bookableItemTabs = ["bookings", "details", "audit", "access"] as const;
export type BookableItemTab = (typeof bookableItemTabs)[number];

export function isBookableItemTab(value: unknown): value is BookableItemTab {
  return bookableItemTabs.some((tab) => tab === value);
}

/** Focuses after the next paint, once the update that mounts or re-enables the element has rendered. */
function focusAfterRender(ref: RefObject<HTMLElement | null>) {
  requestAnimationFrame(() => ref.current?.focus());
}

type LoadedBookableItemPageActionsOptions = {
  configuration: BookingConfiguration;
  globalId: string;
};

export function useLoadedBookableItemPageActions({ configuration, globalId }: LoadedBookableItemPageActionsOptions) {
  const { t } = useTranslation("booking");
  const { t: commonT } = useTranslation("common");
  const target = configuration.target;
  const { edit = false } = useSearch({ from: "/booking/bookable-items/$globalId/{-$tab}/" });
  const navigate = useNavigate({ from: "/booking/bookable-items/$globalId/{-$tab}/" });
  const queryClient = useQueryClient();
  const notices = useBookingNotices();
  const localNotices = useBookingLocalNotices();
  const [saveAnnouncement, setSaveAnnouncement] = useState<"archived" | "restored" | null>(null);
  const [staleEdit, setStaleEdit] = useState(false);
  // The server version loaded after a conflict; the next Save of the kept draft targets it.
  const [conflictVersion, setConflictVersion] = useState<number | null>(null);
  const [rulesSaveBlocked, setRulesSaveBlocked] = useState(false);
  const [rulesDirty, setRulesDirty] = useState(false);
  const [rulesFormVersion, setRulesFormVersion] = useState(0);
  const [archiveOpen, setArchiveOpen] = useState(false);
  const [permanentDeleteOpen, setPermanentDeleteOpen] = useState(false);
  const [permanentDeleteConfirmation, setPermanentDeleteConfirmation] = useState("");
  const [leaveOpen, setLeaveOpen] = useState(false);
  // Set by the handlers that leave edit, so the Edit button takes focus when it mounts again.
  const focusEditOnMount = useRef(false);
  const editButtonRef = (node: HTMLButtonElement | null) => {
    if (!node || !focusEditOnMount.current) return;
    focusEditOnMount.current = false;
    node.focus();
  };
  const saveButtonRef = useRef<HTMLButtonElement>(null);
  const actionsButtonRef = useRef<HTMLButtonElement>(null);
  const canEdit = configuration.capabilities.canEditConfiguration;
  const active = configuration.state === "ACTIVE";
  const editing = active && canEdit && edit;
  const shouldBlockNavigation = useCallback(
    ({ next }: Parameters<ShouldBlockFn>[0]) =>
      next.routeId !== "/booking/bookable-items/$globalId/{-$tab}/" ||
      next.params.globalId !== globalId ||
      !bookableItemSearch(next.search).edit,
    [globalId],
  );
  const releaseRulesDraft = () => {
    const departureHeld = release();
    setRulesDirty(false);
    setRulesFormVersion((current) => current + 1);
    return departureHeld;
  };
  const setEdit = (next: boolean) => navigate({ search: next ? { edit: true } : {}, replace: true });
  const leaveEdit = () => {
    if (releaseRulesDraft()) return;
    focusEditOnMount.current = true;
    void setEdit(false);
  };

  const setTab = (next: BookableItemTab) =>
    void navigate({
      to: "/booking/bookable-items/$globalId/{-$tab}",
      params: { globalId, tab: next === "bookings" ? undefined : next },
      search: editing ? { edit: true } : {},
      replace: true,
      resetScroll: false,
    });

  /** Rereads the item after a conflict, so the page shows the version the server holds. */
  const refetchOnConflict = (statuses: readonly number[]) => async (error: unknown) => {
    if (error instanceof ApiV2ProblemError && statuses.includes(error.status)) {
      await queryClient.refetchQueries({ queryKey: bookingConfigurationTargetQuery(globalId).queryKey });
    }
  };

  const updateOperation = useUpdateBookingConfiguration();
  const deleteOperation = useDeleteBookingConfiguration();
  const leaveOperation = useLeaveBookingConfigurationAccess();
  const updateMutation = useMutation({
    mutationFn: ({ input, version }: { input: BookingConfigurationsUpdate; version: number }) =>
      updateOperation.mutateAsync({ id: configuration.id, data: input, headers: { "If-Match": `"${version}"` } }),
    onMutate: () => setSaveAnnouncement(null),
    onSuccess: async (_data, { input }) => {
      await Promise.all([
        invalidateListBookingConfigurations(queryClient, undefined, { cancelRefetch: false }),
        joinBookingCatalogueRefresh(queryClient),
      ]);
      localNotices.notify({
        id: `bookable-item-${globalId}`,
        tone: "success",
        message: t("bookableItemDetails.update.saved"),
        actions: input.enabled ? (
          <Link
            to="/booking/calendar"
            search={{ target: globalId }}
            className={buttonVariants({ variant: "outline", size: "sm" })}
          >
            {t("bookableItems.feedback.viewCalendar")}
          </Link>
        ) : undefined,
      });
      setStaleEdit(false);
      setConflictVersion(null);
      leaveEdit();
    },
    onError: async (error) => {
      if (error instanceof ApiV2ProblemError && error.status === 412) {
        setStaleEdit(true);
        const queryKey = bookingConfigurationTargetQuery(globalId).queryKey;
        await queryClient.refetchQueries({ queryKey });
        const latest = queryClient.getQueryData<ListBookingConfigurations200>(queryKey);
        const version = latest?.docs?.find(({ id }) => id === configuration.id)?.configurationVersion;
        if (typeof version === "number") setConflictVersion(version);
      }
      // The mutation re-enables Save only after this callback settles.
      focusAfterRender(saveButtonRef);
    },
  });
  const { release } = useDirtyNavigationGuard({
    dirty: editing && rulesDirty,
    pending: editing && updateMutation.isPending,
    shouldBlockNavigation,
  });
  const archiveMutation = useMutation({
    onMutate: () => setSaveAnnouncement(null),
    mutationFn: () =>
      deleteOperation.mutateAsync({
        id: configuration.id,
        headers: { "If-Match": `"${configuration.configurationVersion}"` },
      }),
    onSuccess: async () => {
      await Promise.all([
        invalidateListBookingConfigurations(queryClient, undefined, { cancelRefetch: false }),
        invalidateListBookings(queryClient, undefined, { cancelRefetch: false }),
        joinBookingCatalogueRefresh(queryClient),
        invalidateGetBookingCalendarSubscription(queryClient, configuration.id, { cancelRefetch: false }),
      ]);
      setArchiveOpen(false);
      localNotices.clear();
      setSaveAnnouncement("archived");
      // The mutation re-enables the actions button only after this callback settles.
      focusAfterRender(actionsButtonRef);
    },
    onError: refetchOnConflict([412]),
  });
  const restoreMutation = useMutation({
    onMutate: () => setSaveAnnouncement(null),
    mutationFn: () =>
      updateOperation.mutateAsync({
        id: configuration.id,
        data: { state: "ACTIVE" },
        headers: { "If-Match": `"${configuration.configurationVersion}"` },
      }),
    onSuccess: async () => {
      await Promise.all([
        invalidateListBookingConfigurations(queryClient, undefined, { cancelRefetch: false }),
        invalidateListBookings(queryClient, undefined, { cancelRefetch: false }),
        joinBookingCatalogueRefresh(queryClient),
        invalidateGetBookingCalendarSubscription(queryClient, configuration.id, { cancelRefetch: false }),
      ]);
      setSaveAnnouncement("restored");
      // The mutation re-enables the actions button only after this callback settles.
      focusAfterRender(actionsButtonRef);
    },
    onError: refetchOnConflict([412]),
  });
  const permanentDeleteMutation = useMutation({
    mutationFn: () =>
      deleteOperation.mutateAsync({
        id: configuration.id,
        headers: { "If-Match": `"${configuration.configurationVersion}"` },
        params: { permanent: true },
      }),
    onSuccess: async () => {
      await Promise.all([
        invalidateListBookingConfigurations(queryClient, undefined, { cancelRefetch: false }),
        queryClient.invalidateQueries({ queryKey: getSearchBookingConfigurationTargetsQueryKey() }),
      ]);
      setPermanentDeleteOpen(false);
      notices.notify("bookable-items", {
        id: `bookable-item-${globalId}`,
        tone: "success",
        message: t("bookableItems.feedback.deleted", {
          item: target?.value.name ?? commonT("values.unknownItem"),
        }),
      });
      if (!releaseRulesDraft()) void navigate({ to: "/booking/all-items" });
    },
    onError: refetchOnConflict([409, 412]),
  });
  const leaveMutation = useMutation({
    mutationFn: () => leaveOperation.mutateAsync({ id: configuration.id }),
    onSuccess: async () => {
      await Promise.all([
        invalidateListBookingConfigurations(queryClient, undefined, { cancelRefetch: false }),
        joinBookingCatalogueRefresh(queryClient),
      ]);
      setLeaveOpen(false);
      if (!releaseRulesDraft()) void navigate({ to: "/booking" });
    },
  });

  useEffect(() => {
    if (!editing) setRulesDirty(false);
  }, [editing]);

  const cancelEdit = () => {
    setSaveAnnouncement(null);
    setStaleEdit(false);
    setConflictVersion(null);
    leaveEdit();
  };

  const discardConflictedDraft = () => {
    updateMutation.reset();
    setStaleEdit(false);
    setConflictVersion(null);
  };

  const handleLifecycleAction = (action: BookingConfigurationLifecycleAction) => {
    if (action === "archive") setArchiveOpen(true);
    if (action === "restore") restoreMutation.mutate();
    if (action === "permanent-delete") {
      setPermanentDeleteConfirmation("");
      setPermanentDeleteOpen(true);
    }
  };

  return {
    saveAnnouncement,
    staleEdit,
    archiveOpen,
    setArchiveOpen,
    permanentDeleteOpen,
    setPermanentDeleteOpen,
    permanentDeleteConfirmation,
    setPermanentDeleteConfirmation,
    leaveOpen,
    setLeaveOpen,
    editButtonRef,
    saveButtonRef,
    actionsButtonRef,
    canEdit,
    active,
    editing,
    setEdit,
    setTab,
    updateMutation,
    archiveMutation,
    restoreMutation,
    permanentDeleteMutation,
    leaveMutation,
    cancelEdit,
    rulesFormVersion,
    setRulesDirty,
    handleLifecycleAction,
    rulesSaveBlocked,
    setRulesSaveBlocked,
    conflictVersion,
    discardConflictedDraft,
    localNotices,
  };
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
