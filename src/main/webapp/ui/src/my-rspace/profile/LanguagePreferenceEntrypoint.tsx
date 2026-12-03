import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
import { ensureApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import { LanguageChoiceProvider } from "@/modules/common/language/useLanguageChoice";
import { QueryBoundary } from "@/modules/common/queries/QueryBoundary";
import LanguagePreference from "./LanguagePreference";

/**
 * Mounts the Language field in its own React root: the app bar's root does not reach this part of the page, so it
 * has its own query client and save.
 */
export function mountLanguagePreference(container: HTMLElement, reload?: () => void): Root {
  // The app bar on the same page usually installed the provider already.
  ensureApiV2TokenProvider();
  const root = createRoot(container);
  root.render(
    <StrictMode>
      <QueryClientProvider client={new QueryClient()}>
        <I18nRoot namespaces={["common"]}>
          <LanguageChoiceProvider reload={reload}>
            {/* Nothing while the preference loads or after it fails, so the rest of My Profile stays usable. */}
            <QueryBoundary fallback={null} error={() => null}>
              <LanguagePreference />
            </QueryBoundary>
          </LanguageChoiceProvider>
        </I18nRoot>
      </QueryClientProvider>
    </StrictMode>,
  );
  return root;
}

const container = document.getElementById("languagePreference");
if (container) mountLanguagePreference(container);
