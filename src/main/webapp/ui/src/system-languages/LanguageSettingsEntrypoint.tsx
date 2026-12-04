import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot, type Root } from "react-dom/client";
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

/*
 * System > Configuration > Languages, the first Base UI island on a JSP page. config.jsp loads every other section
 * into #mainArea; this one renders into its own #languagesArea, in a shadow root so Tailwind's preflight and the legacy
 * Bootstrap styles never meet.
 */

/** The open section's root and query client live on #languagesArea, as the page's other islands keep theirs. */
type LanguagesArea = HTMLElement & { languagesSection?: { root: Root; queryClient: QueryClient } };

function areas() {
  return {
    mainArea: document.getElementById("mainArea"),
    languagesArea: document.getElementById("languagesArea") as LanguagesArea | null,
  };
}

function isOpen(): boolean {
  return areas().languagesArea?.languagesSection !== undefined;
}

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

/** Renders the section into #languagesArea and hides #mainArea; a pending legacy response then lands out of sight. */
function openLanguagesSection(): void {
  const { mainArea, languagesArea } = areas();
  if (!languagesArea) return;
  closeLanguagesSection();
  ensureApiV2TokenProvider();

  const host = document.createElement("div");
  languagesArea.replaceChildren(host);
  const shadowRoot = host.attachShadow({ mode: "open" });
  adoptIslandStyles(shadowRoot);
  const container = document.createElement("div");
  // html and body rules do not reach into the shadow root.
  container.className = "bg-background font-sans text-base text-foreground antialiased";
  shadowRoot.appendChild(container);

  mainArea?.setAttribute("hidden", "");
  languagesArea.removeAttribute("hidden");

  const queryClient = new QueryClient();
  const root = createRoot(container);
  languagesArea.languagesSection = { root, queryClient };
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
}

/** Unmounts the section, discarding unsaved edits, and shows #mainArea again. */
export function closeLanguagesSection(): void {
  const { mainArea, languagesArea } = areas();
  if (languagesArea?.languagesSection) {
    languagesArea.languagesSection.root.unmount();
    languagesArea.languagesSection.queryClient.clear();
    languagesArea.languagesSection = undefined;
  }
  languagesArea?.replaceChildren();
  languagesArea?.setAttribute("hidden", "");
  mainArea?.removeAttribute("hidden");
}

/**
 * One delegated listener for the section buttons: Languages opens the section, any other button closes it. Languages
 * again, while the section is open, keeps it and its unsaved edits.
 */
function onSectionButtonClick(event: MouseEvent): void {
  if (!(event.target instanceof Element)) return;
  const button = event.target.closest(".buttonsBelowTopBar a");
  if (!button) return;
  if (button.id === "languagesLink") {
    event.preventDefault();
    if (!isOpen()) openLanguagesSection();
  } else if (isOpen()) {
    closeLanguagesSection();
  }
}

document.addEventListener("click", onSectionButtonClick);
