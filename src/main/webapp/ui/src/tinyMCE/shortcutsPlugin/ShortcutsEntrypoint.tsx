import { createRoot } from "react-dom/client";
import { MuiCssLayerProvider } from "@/components/MuiCssLayerProvider";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import Shortcuts from "@/tinyMCE/shortcutsPlugin/Shortcuts";

document.addEventListener("DOMContentLoaded", () => {
  const domContainer = document.getElementById("tinymce-shortcuts");
  const root = createRoot(domContainer as HTMLElement);
  root.render(
    <I18nRoot namespaces={["workspace", "common"]}>
      <MuiCssLayerProvider>
        <Shortcuts />
      </MuiCssLayerProvider>
    </I18nRoot>,
  );
  // Fallback for the plugin's shortcuts-closed event: some engines fire
  // pagehide when TinyMCE removes the dialog iframe. A persisted pagehide puts
  // the page in the back/forward cache and pageshow restores it, so keep the
  // dialog mounted then.
  const onPageHide = (event: PageTransitionEvent) => {
    if (event.persisted) return;
    window.removeEventListener("pagehide", onPageHide);
    root.unmount();
  };
  window.addEventListener("pagehide", onPageHide);
});
