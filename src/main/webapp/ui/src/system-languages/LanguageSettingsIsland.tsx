import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { useTranslation } from "react-i18next";
import { ensureApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import { baseUiRichTextComponents } from "@/modules/common/i18n/TransRichText";
import { QueryBoundary } from "@/modules/common/queries/QueryBoundary";
import { Alert, AlertAction, AlertDescription } from "@/modules/common/ui/alert";
import { Button } from "@/modules/common/ui/button";
import { Spinner } from "@/modules/common/ui/spinner";
import { adoptIslandStyles } from "./islandStyles";
import { LanguageSettingsSection } from "./LanguageSettingsSection";

/** The settings could not be read; Retry reads them again without leaving the section. */
function LoadFailed({ onRetry }: { onRetry: () => void }) {
  const { t } = useTranslation(["system", "common"]);
  return (
    <Alert variant="destructive" className="m-4 max-w-2xl">
      <AlertDescription>{t("languages.loadFailed")}</AlertDescription>
      <AlertAction>
        <Button type="button" variant="outline" size="sm" onClick={onRetry}>
          {t("common:actions.retry")}
        </Button>
      </AlertAction>
    </Alert>
  );
}

/**
 * Renders the Languages section into a shadow root, with its own styles and query client. The returned function
 * unmounts it and drops the settings it read.
 */
export function renderLanguagesSection(shadowRoot: ShadowRoot): () => void {
  ensureApiV2TokenProvider();
  adoptIslandStyles(shadowRoot);
  const container = document.createElement("div");
  // html and body rules do not reach into the shadow root.
  container.className = "bg-background font-sans text-base text-foreground antialiased";
  shadowRoot.appendChild(container);

  const queryClient = new QueryClient();
  const root = createRoot(container);
  root.render(
    <StrictMode>
      <QueryClientProvider client={queryClient}>
        <I18nRoot
          namespaces={["system"]}
          componentMap={baseUiRichTextComponents}
          fallback={<Spinner className="m-4" />}
        >
          <QueryBoundary fallback={<Spinner className="m-4" />} error={({ retry }) => <LoadFailed onRetry={retry} />}>
            <LanguageSettingsSection />
          </QueryBoundary>
        </I18nRoot>
      </QueryClientProvider>
    </StrictMode>,
  );
  return () => {
    root.unmount();
    queryClient.clear();
  };
}
