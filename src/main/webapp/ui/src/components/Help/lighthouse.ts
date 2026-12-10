/*
 * Loads the external Lighthouse help widget the first time someone asks for
 * help, once per page however many help buttons the page renders.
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
      onNavigate?: ({ page }: { page: string }) => void;
    };
  }
}

export const LIGHTHOUSE_SCRIPT_ORIGIN = "https://lighthouse.helpdocs.io";

/**
 * How long to wait for the widget to report that it is ready before falling
 * back to the documentation site.
 */
export const LIGHTHOUSE_LOAD_TIMEOUT_MS = 10_000;

export type LighthouseOptions = {
  i18n: Window["hdlh"]["i18n"];
  /**
   * Whether the Intercom live chat is available. Unless it is, the widget's
   * contact page opens an email to support instead.
   */
  livechatEnabled: boolean;
};

let loading: Promise<void> | null = null;
let ready = false;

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

function startLoading({ i18n, livechatEnabled }: LighthouseOptions): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    const timeout = setTimeout(() => {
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
        wireUpIntercom();
        ready = true;
        clearTimeout(timeout);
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
    };
    if (!livechatEnabled) {
      /*
       * Analytics is disabled on many deployments due to GDPR and other data
       * privacy concerns of many customers. When this is the case, we disable
       * the intercom functionality that handles personal identifiable
       * information, such as the contact-us form.
       */
      window.hdlh.onNavigate = ({ page }: { page: string }) => {
        if (page !== "contact") return;
        window.open("mailto:support@researchspace.com", "_blank");
        window.Lighthouse.hide();
      };
    }

    const script = document.createElement("script");
    script.async = true;
    script.src = `${LIGHTHOUSE_SCRIPT_ORIGIN}/load?t=${Date.now()}`;
    script.addEventListener("error", () => {
      clearTimeout(timeout);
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
export function loadLighthouse(options: LighthouseOptions): Promise<void> {
  if (ready) return Promise.resolve();
  loading ??= startLoading(options);
  return loading;
}

/**
 * Forgets the module state so each test starts with a page that has not
 * loaded the widget.
 */
export function resetLighthouseForTests(): void {
  loading = null;
  ready = false;
}
