/*
 * Loads the external Lighthouse help widget the first time someone asks for
 * help, once per page however many help buttons the page renders, and shares
 * its loading state with all of them.
 */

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

let decideLivechat: (enabled: boolean) => void = () => {};
let livechatEnabled: Promise<boolean> = new Promise((resolve) => {
  decideLivechat = resolve;
});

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

/**
 * Records whether the Intercom live chat is available, once the livechat
 * properties request has answered (false if it failed). The first answer on
 * the page wins. Until then the widget waits before wiring up Intercom or
 * routing its contact page.
 */
export function setLivechatEnabled(enabled: boolean): void {
  decideLivechat(enabled);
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
        void livechatEnabled.then((enabled) => {
          if (enabled) return;
          /*
           * Analytics is disabled on many deployments due to GDPR and other
           * data privacy concerns of many customers. When this is the case, we
           * disable the intercom functionality that handles personal
           * identifiable information, such as the contact-us form.
           */
          window.open("mailto:support@researchspace.com", "_blank");
          window.Lighthouse.hide();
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
  livechatEnabled = new Promise((resolve) => {
    decideLivechat = resolve;
  });
}
