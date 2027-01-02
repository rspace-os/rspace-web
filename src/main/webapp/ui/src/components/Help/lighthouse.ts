/*
 * Loads the external Lighthouse help widget the first time someone asks for
 * help, once per page however many help buttons the page renders, and shares
 * its loading state with all of them. The live chat settings are also fetched
 * and Intercom booted once per page, so every help button sees one outcome.
 */

import { Intercom } from "@intercom/messenger-js-sdk";
import axios from "@/common/axios";

declare global {
  interface Window {
    Lighthouse: {
      hide: () => void;
      show: () => void;
      showButton: () => void;
      hideButton: () => void;
    };
    hdlh: {
      widget_key: string;
      logo: string;
      launcher_button_image: string;
      brand: string;
      color_mode: string;
      disable_authorship: boolean;
      suggestions: string[];
      i18n: {
        contact_button: string;
        search_placeholder: string;
        view_all: string;
        suggested_articles: string;
      };
      onReady: () => void;
      onShow: () => void;
      onLoad: () => void;
      onHide: () => void;
      onNavigate: ({ page }: { page: string }) => void;
    };
  }
}

export const LIGHTHOUSE_SCRIPT_ORIGIN = "https://lighthouse.helpdocs.io";

export const SUPPORT_EMAIL_URL = "mailto:support@researchspace.com";

const LIVECHAT_REQUEST_TIMEOUT_MS = 60 * 60 * 1000;

/**
 * How long to wait for the widget to report that it is ready before falling
 * back to the documentation site. A blocked script fails straight away, so
 * this only covers a load that hangs. A widget that becomes ready later is
 * still used from the next Help click.
 */
export const LIGHTHOUSE_LOAD_TIMEOUT_MS = 5_000;

export type LighthouseStatus = "idle" | "loading" | "ready" | "failed";

let status: LighthouseStatus = "idle";
let loading: Promise<void> | null = null;
const subscribers = new Set<() => void>();

let livechatRequested = false;
let livechatDecision: boolean | null = null;
let decideLivechat: (enabled: boolean) => void = () => {};
let livechatEnabled: Promise<boolean> = new Promise((resolve) => {
  decideLivechat = resolve;
});
let offerSupportEmail: (() => void) | null = null;

function setStatus(next: LighthouseStatus): void {
  status = next;
  for (const subscriber of subscribers) subscriber();
}

/** For `useSyncExternalStore`: notifies when the widget's status changes. */
export function subscribeToLighthouse(onChange: () => void): () => void {
  subscribers.add(onChange);
  return () => {
    subscribers.delete(onChange);
  };
}

/** For `useSyncExternalStore`: the widget's current status on this page. */
export function getLighthouseStatus(): LighthouseStatus {
  return status;
}

function setLivechatEnabled(enabled: boolean): void {
  livechatDecision = enabled;
  decideLivechat(enabled);
}

/**
 * Fetches the live chat settings and boots Intercom when live chat is enabled,
 * on the first call only; later calls on the same page do nothing. Until the
 * answer arrives (false if the request fails) the widget waits before wiring
 * up Intercom or routing its contact page.
 */
export function loadLivechatSettings(): void {
  if (livechatRequested) return;
  livechatRequested = true;
  void (async () => {
    try {
      const {
        data: { livechatEnabled: enabled, livechatServerKey, livechatUserId },
      } = await axios.get<{
        livechatEnabled: boolean;
        livechatServerKey: string;
        livechatUserId: string;
      }>("/session/ajax/livechatProperties", { timeout: LIVECHAT_REQUEST_TIMEOUT_MS });
      if (enabled) {
        Intercom({
          app_id: livechatServerKey,
          user_id: livechatUserId,
          hide_default_launcher: true,
        });
      }
      setLivechatEnabled(Boolean(enabled));
    } catch (e) {
      console.warn("Could not load the live chat settings; contact requests will offer an email", e);
      setLivechatEnabled(false);
    }
  })();
}

/**
 * Sets what happens when someone opens the widget's contact page while the
 * live chat answer is still pending and it then turns out to be unavailable.
 * By then opening an email would no longer count as a user action, so the
 * help button that last opened the widget offers an email link instead. The
 * handler is replaced by each opener.
 */
export function setSupportEmailOffer(handler: () => void): void {
  offerSupportEmail = handler;
}

/**
 * Clears the support email offer if it is still the given handler, for a help
 * button that unmounts.
 */
export function clearSupportEmailOffer(handler: () => void): void {
  if (offerSupportEmail === handler) offerSupportEmail = null;
}

function wireUpIntercom(): void {
  try {
    if (typeof window.Intercom !== "undefined") {
      const intercom = window.Intercom;
      (intercom as unknown as (event: "onShow", cb: () => void) => void)("onShow", () => {
        window.Lighthouse.hide();
        window.Lighthouse.showButton();
      });
      (intercom as unknown as (event: "onHide", cb: () => void) => void)("onHide", () => {
        window.Lighthouse.show();
      });
      if (document.getElementById("intercom-container")) {
        window.Lighthouse.showButton();
      }
    }
  } catch (e) {
    // Wiring up the optional Intercom live-chat integration must never
    // block the help button from becoming usable.
    console.warn("Failed to wire up Intercom with the help widget", e);
  }
}

function startLoading(i18n: Window["hdlh"]["i18n"]): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    const timeout = setTimeout(() => {
      setStatus("failed");
      reject(new Error("The help widget did not load in time"));
    }, LIGHTHOUSE_LOAD_TIMEOUT_MS);

    window.hdlh = {
      widget_key: "anqvq7xcs3n2jzflnzp7",
      logo: "/images/helplogo.svg",
      launcher_button_image: "/images/helplogo.svg",
      brand: "Support",
      color_mode: "light",
      disable_authorship: true,
      suggestions: ["article:pfsj1e1u7j", "article:xw0ds8tee1", "article:bzgr8ea9e3", "article:dagfzhl3yw"],
      i18n,
      onReady() {
        clearTimeout(timeout);
        void livechatEnabled.then((enabled) => {
          if (enabled) wireUpIntercom();
        });
        setStatus("ready");
        resolve();
      },
      onShow() {
        if (typeof window.Intercom !== "undefined") {
          const intercom = window.Intercom;
          (intercom as unknown as (action: "hide") => void)("hide");
        }
      },
      onLoad() {
        window.Lighthouse.hideButton();
      },
      onHide() {
        window.Lighthouse.hideButton();
      },
      onNavigate({ page }) {
        if (page !== "contact") return;
        /*
         * Analytics is disabled on many deployments due to GDPR and other
         * data privacy concerns of many customers. When this is the case, we
         * disable the intercom functionality that handles personal
         * identifiable information, such as the contact-us form.
         */
        if (livechatDecision !== null) {
          if (!livechatDecision) {
            window.open(SUPPORT_EMAIL_URL, "_blank");
            window.Lighthouse.hide();
          }
          return;
        }
        void livechatEnabled.then((enabled) => {
          if (enabled) return;
          window.Lighthouse.hide();
          if (offerSupportEmail) offerSupportEmail();
          else window.open(SUPPORT_EMAIL_URL, "_blank");
        });
      },
    };

    const script = document.createElement("script");
    script.async = true;
    script.src = `${LIGHTHOUSE_SCRIPT_ORIGIN}/load?t=${Date.now()}`;
    script.addEventListener("error", () => {
      clearTimeout(timeout);
      setStatus("failed");
      reject(new Error("The help widget could not be loaded"));
    });
    document.head.appendChild(script);
  });
}

/**
 * Resolves once the Lighthouse widget is ready to be shown. The script is
 * injected on the first call only; later calls share its outcome, except that
 * a widget which becomes ready after the timeout is used from then on.
 */
export function loadLighthouse(i18n: Window["hdlh"]["i18n"]): Promise<void> {
  if (status === "ready") return Promise.resolve();
  if (!loading) {
    loading = startLoading(i18n);
    setStatus("loading");
  }
  return loading;
}

/**
 * Forgets the module state so each test starts with a page that has not
 * loaded the widget or heard about live chat.
 */
export function resetLighthouseForTests(): void {
  loading = null;
  status = "idle";
  livechatRequested = false;
  livechatDecision = null;
  offerSupportEmail = null;
  livechatEnabled = new Promise((resolve) => {
    decideLivechat = resolve;
  });
}
