import { type QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
import { ensureApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import { LanguageChoiceProvider } from "@/modules/common/language/useLanguageChoice";
import { pageQueryClient } from "@/modules/common/queries/pageQueryClient";
import { QueryBoundary } from "@/modules/common/queries/QueryBoundary";
import LanguageField from "./LanguageField";

/**
 * Mounts the Language field in its own React root: the app bar's root does not reach this part of the page, so it
 * has its own save. Pass the app bar's query client, so the page reads the preference once and a save in either
 * shows in both.
 */
export function mountLanguagePreference(
  container: HTMLElement,
  { queryClient, reload }: { queryClient: QueryClient; reload?: () => void },
): Root {
  // The app bar on the same page usually installed the provider already.
  ensureApiV2TokenProvider();
  const root = createRoot(container);
  root.render(
    <StrictMode>
      <QueryClientProvider client={queryClient}>
        <I18nRoot namespaces={["common"]}>
          <LanguageChoiceProvider reload={reload}>
            {/* Nothing while the preference loads or after it fails, so the rest of My Profile stays usable. */}
            <QueryBoundary fallback={null} error={() => null}>
              <LanguageField />
            </QueryBoundary>
          </LanguageChoiceProvider>
        </I18nRoot>
      </QueryClientProvider>
    </StrictMode>,
  );
  return root;
}

const container = document.getElementById("languagePreference");
if (container) mountLanguagePreference(container, { queryClient: pageQueryClient });
