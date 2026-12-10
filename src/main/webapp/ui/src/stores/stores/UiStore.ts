import { pick } from "es-toolkit";
import { action, computed, makeObservable, observable, observableRef } from "mobx";
import type React from "react";
import { isMobile } from "react-device-detect";
import i18n from "@/modules/common/i18n";
import theme from "../../theme";
import type { Panel } from "../../util/types";
import { match } from "../../util/Util";
import type { Alert } from "../contexts/Alert";
import type { RootStore } from "./RootStore";

type ConfirmationDialogProps = {
  title: React.ReactNode;
  message: React.ReactNode;
  yesLabel: string;
  noLabel: string;
  yes: () => void;
  no: () => void;
  confirmationSpinner: boolean;
};

const beforeUnloadAction: EventListener = (e: Event) => {
  e.preventDefault();
  // @ts-expect-error deprecated
  e.returnValue = "";
};

const breakpoints: Record<"xs" | "sm" | "md" | "lg" | "xl", symbol> = Object.freeze({
  xs: Symbol("xs"),
  sm: Symbol("sm"),
  md: Symbol("md"),
  lg: Symbol("lg"),
  xl: Symbol("xl"),
});

const isSingleColumnLayout = (viewportSize: (typeof breakpoints)[keyof typeof breakpoints]) =>
  [breakpoints.xs, breakpoints.sm].includes(viewportSize);

export default class UiStore {
  rootStore: RootStore;
  sidebarOpen: boolean = !isMobile;
  visiblePanel: "left" | "right" = "left";
  infoVisible: boolean = false;
  dialogVisiblePanel: "left" | "right" = "left";
  confirmPageNavigation: boolean = false;
  confirmationDialogProps: ConfirmationDialogProps | null = null;
  private settleConfirmation: ((confirmed: boolean) => void) | null = null;
  // @ts-expect-error It is set by the constructor's call to updateViewportSize
  viewportSize: (typeof breakpoints)[keyof typeof breakpoints];
  dirty: boolean = false;
  /*
   * The request last shown on the Requests page, kept here (like the search pages' activeResult in
   * SearchStore) so that leaving the page and returning to it, e.g. with the browser's Back and
   * Forward buttons, shows the same request again.
   */
  lastSelectedSampleRequestId: number | null = null;
  /*
   * Which Requests pane was last shown, so that returning to the page in a single-column layout
   * reopens the details only when the user left with them visible. Recorded by the Requests page's
   * own pane switches rather than read from visiblePanel on leaving, as navigating away resets
   * visiblePanel before the page unmounts.
   */
  lastSampleRequestsPanel: Panel = "left";
  discardChangesCallback: () => Promise<void> = async () => {};

  /*
   * These properties keep a reference to the alert context that is used for
   * displaying alerts across the current webpage. This allows code that is
   * not inside the alert context, nor even within a react context at all
   * (such as the model classes) to display alerts. Where possible, it is
   * better to use the alert context directly as that will make the react
   * component easier to test and potentially reusable outside of Inventory.
   * For more info, see ../contexts/Alert
   */
  addAlert: (alert: Alert) => void = () => {};
  removeAlert: (alert: Alert) => void = () => {};

  /*
   * When batch editing, we don't want popups to appear for each record that the
   * user currently has a lock for. As such, this flag is intended to prevent
   * such dialogs whilst it is true.
   */
  recentBatchEditExpiryCheck: boolean | null = null;

  constructor(rootStore: RootStore) {
    makeObservable(this, {
      sidebarOpen: observable,
      visiblePanel: observable,
      infoVisible: observable,
      dialogVisiblePanel: observable,
      confirmPageNavigation: observable,
      confirmationDialogProps: observableRef,
      viewportSize: observable,
      dirty: observable,
      lastSelectedSampleRequestId: observable,
      setLastSelectedSampleRequestId: action,
      lastSampleRequestsPanel: observable,
      setSampleRequestsPanel: action,
      updateViewportSize: action,
      addAlert: observable,
      toggleSidebar: action,
      removeAlert: observable,
      setVisiblePanel: action,
      setDialogVisiblePanel: action,
      toggleInfo: action,
      setPageNavigationConfirmation: action,
      confirm: action,
      setDirty: action,
      unsetDirty: action,
      closeConfirmationDialog: action,
      isVerySmall: computed,
      isLarge: computed,
      isTouchDevice: computed,
      isSmall: computed,
      alwaysVisibleSidebar: computed,
    });
    this.rootStore = rootStore;
    window.addEventListener("resize", () => {
      const oldViewportSize = this.viewportSize;
      const wasSingleColumnLayout = isSingleColumnLayout(oldViewportSize);

      this.updateViewportSize();
      const isNowSingleColumnLayout = isSingleColumnLayout(this.viewportSize);

      if (!wasSingleColumnLayout && isNowSingleColumnLayout) this.toggleSidebar(false);
      if (wasSingleColumnLayout && !isNowSingleColumnLayout) {
        this.toggleSidebar(true);

        /*
         * Make the first search result the active result when transitioning
         * from a small viewport to a large one.
         */
        const { search } = this.rootStore.searchStore;
        if (!search.activeResult && search.filteredResults.length > 0) {
          void search.setActiveResult();
        }
      }
    });
    this.updateViewportSize();
    this.sidebarOpen = Object.values(
      pick(breakpoints, ["md", "lg", "xl"]),
      // @ts-expect-error this.viewportSize is initialised by the updateViewportSize call above
    ).includes(this.viewportSize);
  }

  updateViewportSize() {
    this.viewportSize = match<number, (typeof breakpoints)[keyof typeof breakpoints]>(
      (Object.keys(breakpoints) as ReadonlyArray<keyof typeof breakpoints>)
        .toReversed()
        .map((bp) => [(width) => width > theme.breakpoints.values[bp], breakpoints[bp]]),
    )(window.innerWidth);
  }

  get isVerySmall(): boolean {
    return this.viewportSize === breakpoints.xs;
  }

  get isLarge(): boolean {
    return this.viewportSize === breakpoints.lg || this.viewportSize === breakpoints.xl;
  }

  get isTouchDevice(): boolean {
    try {
      document.createEvent("TouchEvent");
      return true;
    } catch {
      return false;
    }
  }

  get isSmall(): boolean {
    return this.viewportSize === breakpoints.sm;
  }

  get alwaysVisibleSidebar(): boolean {
    return [breakpoints.sm, breakpoints.md, breakpoints.lg, breakpoints.xl].includes(this.viewportSize);
  }

  toggleSidebar(isOpen: boolean = !this.sidebarOpen): void {
    this.sidebarOpen = isOpen;
  }

  setVisiblePanel(panel: Panel) {
    this.visiblePanel = panel;
  }

  setLastSelectedSampleRequestId(id: number | null) {
    this.lastSelectedSampleRequestId = id;
  }

  /** Shows a Requests page pane, remembering it for the next visit (see lastSampleRequestsPanel). */
  setSampleRequestsPanel(panel: Panel) {
    this.visiblePanel = panel;
    this.lastSampleRequestsPanel = panel;
  }

  setDialogVisiblePanel(panel: Panel) {
    this.dialogVisiblePanel = panel;
  }

  toggleInfo(value: boolean = !this.infoVisible) {
    this.infoVisible = value;
    if (value) {
      this.rootStore.trackingStore.trackEvent("InfoPanelOpened");
    }
  }

  setPageNavigationConfirmation(value: boolean) {
    if (value) {
      if (!this.confirmPageNavigation) {
        window.addEventListener("beforeunload", beforeUnloadAction);
      }
    } else if (this.confirmPageNavigation) {
      window.removeEventListener("beforeunload", beforeUnloadAction);
    }
    this.confirmPageNavigation = value;
  }

  /*
   * A general-purpose confirmation function, designed to mimic the browser's
   * default `confirm` function, but with an asynchronous promise-based
   * interface. It requires that somewhere in the DOM lies the
   * ../../components/Confirm component which will display the confirmation
   * modal once it has been enabled by calling this method. Only one such
   * dialog can be shown at once, both due to a technical limitation and
   * because doing otherwise would be poor UX.
   */
  confirm(
    title: React.ReactNode,
    message: React.ReactNode,
    yesLabel: string = "OK",
    noLabel: string = "Cancel",

    /*
     * onConfirm is a callback function that callers of confirm can pass that
     * will perform some asynchronous action. Whilst that action is being
     * performed the confirmation dialog will stay visible and the "OK" button
     * will turn into a spinner. Once the promise returned by onConfirm
     * resolves, the promise returned by confirm also resolves with true.
     */
    onConfirm?: () => Promise<void>,
  ): Promise<boolean> {
    if (!this.confirmationDialogProps) {
      return new Promise((resolve) => {
        // Settles only while this dialog is still the open one, so a late onConfirm cannot close a newer dialog.
        const settle = action((confirmed: boolean) => {
          if (this.settleConfirmation !== settle) return;
          this.settleConfirmation = null;
          this.confirmationDialogProps = null;
          resolve(confirmed);
        });
        this.settleConfirmation = settle;
        this.confirmationDialogProps = {
          title,
          message,
          yesLabel,
          noLabel,
          yes: action(() => {
            if (onConfirm) {
              if (this.confirmationDialogProps)
                this.confirmationDialogProps = { ...this.confirmationDialogProps, confirmationSpinner: true };
              void onConfirm().then(() => settle(true));
            } else {
              settle(true);
            }
          }),
          no: () => settle(false),
          confirmationSpinner: false,
        };
      });
    }
    throw new Error("Only one confirm dialog may be visible at once.");
  }

  setDirty(discardChangesCallback: () => Promise<void>) {
    /*
     * important that the callback calls unset function below
     * after cleaning up otherwise dirty flag will linger
     */
    this.dirty = true;
    this.discardChangesCallback = discardChangesCallback;
    this.setPageNavigationConfirmation(true);
  }

  unsetDirty() {
    this.dirty = false;
    this.discardChangesCallback = async () => {};
    this.setPageNavigationConfirmation(false);
  }

  confirmDiscardAnyChanges(): Promise<boolean> {
    // returns boolean -- true means the caller is free to navigate away from record
    if (this.dirty) {
      return this.confirm(
        i18n.t("common:dirtyNavigation.title"),
        i18n.t("common:dirtyNavigation.message"),
        i18n.t("common:dirtyNavigation.leave"),
        i18n.t("common:actions.cancel"),
        () => this.discardChangesCallback(),
      );
    }
    return Promise.resolve(true);
  }

  /**
   * Closes the open confirmation dialog, settling its promise with false.
   */
  closeConfirmationDialog() {
    this.settleConfirmation?.(false);
  }
}
