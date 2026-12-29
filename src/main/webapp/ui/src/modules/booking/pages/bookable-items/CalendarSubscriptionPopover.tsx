import { faApple } from "@fortawesome/free-brands-svg-icons/faApple";
import { faGoogle } from "@fortawesome/free-brands-svg-icons/faGoogle";
import { FontAwesomeIcon } from "@fortawesome/react-fontawesome";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CalendarIcon, CalendarPlusIcon, CheckIcon, CopyIcon, LoaderCircleIcon, XIcon } from "lucide-react";
import { useId, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import {
  bookableItemCalendarSubscriptionQuery,
  calendarApplicationUrls,
} from "@/modules/booking/domain/bookableItemCalendarSubscription";
import { isApiV2Problem } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  getGetBookingCalendarSubscriptionQueryKey,
  useCreateBookingCalendarSubscription,
  useRevokeBookingCalendarSubscription,
  useRotateBookingCalendarSubscription,
} from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import { Button, buttonVariants } from "@/modules/common/ui/button";
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from "@/modules/common/ui/input-group";
import {
  Popover,
  PopoverClose,
  PopoverContent,
  PopoverDescription,
  PopoverHeader,
  PopoverTrigger,
} from "@/modules/common/ui/popover";
import { Skeleton } from "@/modules/common/ui/skeleton";

function requireCalendarSubscriptionEtag<T extends { headers: Headers }>(response: T): T {
  if (!response.headers.get("ETag")) throw new Error("Calendar subscription response is missing ETag");
  return response;
}

export function CalendarSubscriptionPopover({
  configurationId,

  archived = false,
}: {
  configurationId: number;

  archived?: boolean;
}) {
  const { t } = useTranslation(["booking", "common"]);
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  // Counts openings and closings; a request compares it when it settles, so only the opening that sent it reacts.
  const openingRef = useRef(0);
  const [clipboardError, setClipboardError] = useState(false);
  const [linkFeedback, setLinkFeedback] = useState<"replaced" | "disconnected" | "copied" | null>(null);
  const linkFeedbackMessages = {
    replaced: t("bookableItemDetails.calendarSubscription.replaced"),
    disconnected: t("bookableItemDetails.calendarSubscription.disconnected"),
    copied: t("bookableItemDetails.calendarSubscription.copied"),
  };
  const [focusTarget, setFocusTarget] = useState<"google" | "create" | "retry" | null>(null);
  // Both break calendars that use the current link, so each is confirmed first.
  const [confirming, setConfirming] = useState<"replace" | "disconnect" | null>(null);
  const popupId = `calendar-subscription-${useId()}`;
  const headingId = `${popupId}-heading`;
  const descriptionId = `${popupId}-description`;
  const fieldId = `${popupId}-url`;
  const copyLabelId = `${fieldId}-label`;
  // Read by the popup's initial focus and by restoreFocusIfUnmoved, outside rendering.
  const headingRef = useRef<HTMLHeadingElement>(null);
  const googleLinkRef = useRef<HTMLAnchorElement | null>(null);
  // The control focused when a change started; focus moves after it only if the user has not moved it since.
  const focusOriginRef = useRef<Element | null>(null);

  const queryKey = getGetBookingCalendarSubscriptionQueryKey(configurationId);
  // Plain useQuery: read only while open; focus follows its inline Retry and refetch results.
  const status = useQuery({ ...bookableItemCalendarSubscriptionQuery(configurationId), enabled: open });

  const beginChange = () => {
    setClipboardError(false);
    setLinkFeedback(null);
    setFocusTarget(null);
    focusOriginRef.current = document.activeElement;
    return { opening: openingRef.current };
  };
  /** Whether the request that returned this context was sent from the popup that is open now. */
  const sameOpening = (context: { opening: number } | undefined) => context?.opening === openingRef.current;
  const restoreFocusIfUnmoved = (target: HTMLElement, headingMayRetainFocus = false) => {
    const active = document.activeElement;
    if (
      !focusOriginRef.current ||
      active === focusOriginRef.current ||
      active === document.body ||
      (headingMayRetainFocus && active === headingRef.current) ||
      (active?.id === popupId && focusOriginRef.current !== null && !focusOriginRef.current.isConnected)
    )
      target.focus();
    focusOriginRef.current = null;
  };

  const createOperation = useCreateBookingCalendarSubscription();
  const rotateOperation = useRotateBookingCalendarSubscription();
  const revokeOperation = useRevokeBookingCalendarSubscription();
  const createMutation = useMutation({
    mutationFn: async () => requireCalendarSubscriptionEtag(await createOperation.mutateAsync({ configurationId })),
    retry: false,
    onMutate: () => {
      // A fresh link supersedes any earlier replace conflict.
      rotateMutation.reset();
      return beginChange();
    },
    onSuccess: async (created, _variables, context) => {
      await queryClient.cancelQueries({ queryKey, exact: true });
      queryClient.setQueryData(queryKey, created);
      if (sameOpening(context)) setFocusTarget("google");
    },
  });
  const rotateMutation = useMutation({
    mutationFn: async (etag: string) =>
      requireCalendarSubscriptionEtag(
        await rotateOperation.mutateAsync({ configurationId, headers: { "If-Match": etag } }),
      ),
    retry: false,
    onMutate: beginChange,
    onSuccess: async (rotated, _etag, context) => {
      await queryClient.cancelQueries({ queryKey, exact: true });
      queryClient.setQueryData(queryKey, rotated);
      if (!sameOpening(context)) return;
      setConfirming(null);
      setLinkFeedback("replaced");
      setFocusTarget("google");
    },
    onError: async (error, _etag, context) => {
      if (isApiV2Problem(error, { status: 412 })) {
        const refreshed = await status.refetch();
        if (!sameOpening(context)) return;
        setConfirming(null);
        if (refreshed.isSuccess && refreshed.data.subscriptionUrl === null) {
          setLinkFeedback("disconnected");
          setFocusTarget("create");
        } else if (
          refreshed.isSuccess
            ? refreshed.data.subscriptionUrl !== null
            : status.data !== undefined && status.data.subscriptionUrl !== null
        ) {
          setFocusTarget("google");
        } else {
          setFocusTarget("retry");
        }
        return;
      }
      if (!sameOpening(context)) return;
      setConfirming(null);
      setFocusTarget("google");
    },
  });
  const revokeMutation = useMutation({
    mutationFn: () => revokeOperation.mutateAsync({ configurationId }),
    retry: false,
    onMutate: beginChange,
    onSuccess: async (_result, _variables, context) => {
      await queryClient.cancelQueries({ queryKey, exact: true });
      const refreshed = await status.refetch();
      if (!sameOpening(context)) return;
      setConfirming(null);
      if (refreshed.isSuccess && refreshed.data.subscriptionUrl === null) {
        setLinkFeedback("disconnected");
        setFocusTarget("create");
      } else if (
        refreshed.isSuccess
          ? refreshed.data.subscriptionUrl !== null
          : status.data !== undefined && status.data.subscriptionUrl !== null
      ) {
        setFocusTarget("google");
      } else {
        setFocusTarget("retry");
      }
    },
    onError: (_error, _variables, context) => {
      if (!sameOpening(context)) return;
      setConfirming(null);
      setFocusTarget("google");
    },
  });
  const changing = createMutation.isPending || rotateMutation.isPending || revokeMutation.isPending;

  const subscriptionUrl = status.data?.subscriptionUrl ?? null;

  const create = createMutation.mutate;
  const createSubscription = () => {
    if (status.data?.subscriptionUrl === null) create();
  };

  /**
   * A ref callback for a focus target. It runs again on every render, so a target that mounts disabled takes focus
   * once its change settles.
   */
  const focusWhenTarget = (target: "google" | "create" | "retry") => (node: HTMLElement | null) => {
    if (!node || !open || changing || focusTarget !== target) return;
    const focus = () => {
      restoreFocusIfUnmoved(node, true);
      setFocusTarget(null);
    };
    if (target !== "google") {
      focus();
      return;
    }
    // Wait for the removed action's focus fallback before choosing the calendar link.
    const frame = requestAnimationFrame(focus);
    return () => cancelAnimationFrame(frame);
  };

  const close = () => {
    openingRef.current += 1;
    setOpen(false);
    setFocusTarget(null);
    focusOriginRef.current = null;
    setLinkFeedback(null);
    setConfirming(null);
    setClipboardError(false);
    rotateMutation.reset();
    revokeMutation.reset();
  };

  const copyLink = async () => {
    if (subscriptionUrl === null) return;
    setClipboardError(false);
    setLinkFeedback(null);
    try {
      await navigator.clipboard.writeText(subscriptionUrl);
      setLinkFeedback("copied");
    } catch {
      setClipboardError(true);
      setLinkFeedback(null);
    }
  };

  const calendarLinks = () => {
    if (subscriptionUrl === null) return null;
    const apps = calendarApplicationUrls(subscriptionUrl);
    return (
      <div className="space-y-5">
        <div className="space-y-2">
          <p className="text-sm font-medium">{t("bookableItemDetails.calendarSubscription.appPrompt")}</p>
          <div className="flex flex-wrap gap-2">
            <a className={buttonVariants({ variant: "outline", className: "min-w-0 px-2" })} href={apps.apple}>
              <FontAwesomeIcon icon={faApple} className="size-4" />
              {t("bookableItemDetails.calendarSubscription.apple")}
            </a>
            <a
              ref={(node) => {
                googleLinkRef.current = node;
                const cancelFocus = focusWhenTarget("google")(node);
                return () => {
                  googleLinkRef.current = null;
                  cancelFocus?.();
                };
              }}
              className={buttonVariants({ variant: "outline", className: "min-w-0 px-2" })}
              href={apps.google}
              target="_blank"
              rel="noreferrer"
            >
              <FontAwesomeIcon icon={faGoogle} className="size-4" />
              {t("bookableItemDetails.calendarSubscription.google")}
            </a>
            <a className={buttonVariants({ variant: "outline", className: "min-w-0 px-2" })} href={apps.other}>
              <CalendarIcon aria-hidden="true" />
              {t("bookableItemDetails.calendarSubscription.other")}
            </a>
          </div>
        </div>
        <div className="space-y-2">
          <label id={copyLabelId} htmlFor={fieldId} className="text-sm font-medium">
            {t("bookableItemDetails.calendarSubscription.copyPrompt")}
          </label>
          <InputGroup aria-labelledby={copyLabelId}>
            <InputGroupInput id={fieldId} readOnly value={subscriptionUrl} className="font-mono text-xs" />
            <InputGroupAddon align="inline-end">
              <InputGroupButton
                size="icon-xs"
                aria-label={t("bookableItemDetails.calendarSubscription.copy")}
                onClick={() => void copyLink()}
              >
                {linkFeedback === "copied" ? <CheckIcon aria-hidden="true" /> : <CopyIcon aria-hidden="true" />}
              </InputGroupButton>
            </InputGroupAddon>
          </InputGroup>
        </div>
        {manageLink()}
      </div>
    );
  };

  const manageLink = () => {
    const rotateConflict = isApiV2Problem(rotateMutation.error, { status: 412 });
    return (
      <div className="space-y-2 border-t pt-4">
        {confirming ? (
          <div className="space-y-2">
            <p className="text-sm">
              {confirming === "replace"
                ? t("bookableItemDetails.calendarSubscription.replaceWarning")
                : t("bookableItemDetails.calendarSubscription.disconnectWarning")}
            </p>
            <div className="flex flex-wrap gap-2">
              <Button
                type="button"
                variant="destructive"
                size="sm"
                disabled={changing || status.data === undefined}
                focusableWhenDisabled={rotateMutation.isPending || revokeMutation.isPending}
                aria-busy={rotateMutation.isPending || revokeMutation.isPending}
                onClick={() =>
                  confirming === "replace"
                    ? status.data && rotateMutation.mutate(status.data.etag)
                    : revokeMutation.mutate()
                }
              >
                {confirming === "replace"
                  ? t("bookableItemDetails.calendarSubscription.replaceConfirm")
                  : t("bookableItemDetails.calendarSubscription.disconnectConfirm")}
              </Button>
              <Button type="button" variant="outline" size="sm" onClick={() => setConfirming(null)}>
                {t("common:actions.cancel")}
              </Button>
            </div>
          </div>
        ) : (
          <div className="flex flex-wrap gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={changing}
              onClick={() => {
                rotateMutation.reset();
                setConfirming("replace");
              }}
            >
              {t("bookableItemDetails.calendarSubscription.replace")}
            </Button>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              disabled={changing}
              onClick={() => {
                revokeMutation.reset();
                setConfirming("disconnect");
              }}
            >
              {t("bookableItemDetails.calendarSubscription.disconnect")}
            </Button>
          </div>
        )}
        {rotateConflict ? (
          <p role="alert" className="text-sm">
            {t("bookableItemDetails.calendarSubscription.replaceConflict")}
          </p>
        ) : rotateMutation.isError || revokeMutation.isError ? (
          <p role="alert" className="text-sm text-destructive">
            {t("bookableItemDetails.calendarSubscription.changeError")}
          </p>
        ) : null}
      </div>
    );
  };

  const content = () => {
    if (subscriptionUrl !== null) return calendarLinks();
    if (status.isPending) {
      return (
        <div aria-busy="true" className="space-y-3">
          <p role="status" className="sr-only">
            {t("bookableItemDetails.calendarSubscription.loading")}
          </p>
          <Skeleton aria-hidden="true" className="h-9 w-full" />
          <Skeleton aria-hidden="true" className="h-9 w-full" />
        </div>
      );
    }
    if (status.isError || status.data === undefined) {
      return (
        <div className="space-y-3">
          <p role="alert">{t("bookableItemDetails.calendarSubscription.statusError")}</p>
          <Button
            ref={focusWhenTarget("retry")}
            type="button"
            variant="outline"
            disabled={status.isFetching}
            onClick={() => void status.refetch()}
          >
            {t("bookableItemDetails.calendarSubscription.retry")}
          </Button>
        </div>
      );
    }
    if (archived) {
      return (
        <p role="status" className="text-muted-foreground">
          {t("bookableItemDetails.calendarSubscription.archivedUnavailable")}
        </p>
      );
    }
    if (createMutation.isError) {
      return (
        <div className="space-y-3">
          <p role="alert">{t("bookableItemDetails.calendarSubscription.generateError")}</p>
          <Button
            ref={focusWhenTarget("retry")}
            type="button"
            variant="outline"
            disabled={changing}
            onClick={createSubscription}
          >
            {t("bookableItemDetails.calendarSubscription.retry")}
          </Button>
        </div>
      );
    }
    if (!createMutation.isPending) {
      return (
        <div className="space-y-3">
          <Button
            ref={focusWhenTarget("create")}
            type="button"
            variant="outline"
            disabled={changing}
            onClick={createSubscription}
          >
            {t("bookableItemDetails.calendarSubscription.create")}
          </Button>
        </div>
      );
    }
    return (
      <p role="status" className="flex items-center gap-2 text-muted-foreground">
        <LoaderCircleIcon aria-hidden="true" className="animate-spin" />
        {t("bookableItemDetails.calendarSubscription.generating")}
      </p>
    );
  };

  return (
    <Popover
      open={open}
      onOpenChange={(nextOpen) => {
        if (nextOpen) {
          openingRef.current += 1;
          setOpen(true);
        } else close();
      }}
    >
      <PopoverTrigger
        render={<Button type="button" variant="outline" size="sm" className="shrink-0" />}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={popupId}
      >
        <CalendarPlusIcon aria-hidden="true" />
        {t("bookableItemDetails.calendarSubscription.trigger")}
      </PopoverTrigger>
      <PopoverContent
        id={popupId}
        role="dialog"
        aria-labelledby={headingId}
        aria-describedby={descriptionId}
        initialFocus={() => googleLinkRef.current ?? headingRef.current}
        align="end"
        collisionPadding={8}
        className="w-[min(24rem,calc(100vw-1rem))] max-w-[calc(100vw-1rem)] rounded-sm"
      >
        <PopoverHeader className="relative pr-8">
          <h2 ref={headingRef} id={headingId} tabIndex={-1} className="text-base font-medium outline-none">
            {t("bookableItemDetails.calendarSubscription.title")}
          </h2>
          <PopoverDescription id={descriptionId}>
            {t("bookableItemDetails.calendarSubscription.description")}
          </PopoverDescription>
          <PopoverClose
            render={<Button type="button" variant="ghost" size="icon-sm" className="absolute top-0 right-0" />}
            aria-label={t("bookableItemDetails.calendarSubscription.close")}
          >
            <XIcon aria-hidden="true" />
          </PopoverClose>
        </PopoverHeader>
        <p role="status" className="sr-only">
          {linkFeedback ? linkFeedbackMessages[linkFeedback] : null}
        </p>
        {content()}
        <p role="alert" className={clipboardError ? "text-sm text-destructive" : "sr-only"}>
          {clipboardError ? t("bookableItemDetails.calendarSubscription.copyError") : null}
        </p>
      </PopoverContent>
    </Popover>
  );
}
