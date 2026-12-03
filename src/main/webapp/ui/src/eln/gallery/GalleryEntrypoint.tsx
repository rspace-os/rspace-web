import React from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router";
import LoaderCircular from "../../components/LoadingCircular";
import { ensureApiV2TokenProvider } from "../../modules/common/api/v2/tokenProvider";
import I18nRoot from "../../modules/common/i18n/I18nRoot";
import { Gallery } from "./index";

// The feature-flag devtools and the app bar's Language entry make REST API v2 calls, which need the page's token
// provider; one provider per page, whichever entry point loads first.
ensureApiV2TokenProvider();

window.addEventListener("load", () => {
  const domContainer = document.getElementById("app");
  if (domContainer && domContainer.dataset.reactRootMounted !== "true") {
    domContainer.dataset.reactRootMounted = "true";
    window.scrollTo(0, 1);

    const root = createRoot(domContainer);
    root.render(
      <React.StrictMode>
        <I18nRoot namespaces={["gallery", "common", "about", "inventory"]} fallback={<LoaderCircular />}>
          <BrowserRouter>
            <Gallery canUseDevtools={domContainer.dataset.canUseDevtools === "true"} />
          </BrowserRouter>
        </I18nRoot>
      </React.StrictMode>,
    );
  }
});
