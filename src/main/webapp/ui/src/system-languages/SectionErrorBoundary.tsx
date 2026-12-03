import { Component, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Alert, AlertDescription } from "@/modules/common/ui/alert";

function LoadFailed() {
  const { t } = useTranslation("system");
  return (
    <Alert variant="destructive" className="m-4 max-w-2xl">
      <AlertDescription>{t("languages.loadFailed")}</AlertDescription>
    </Alert>
  );
}

/** Shows that the section could not load, without taking down the rest of the page. */
export class SectionErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  override state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  override componentDidCatch(error: unknown) {
    console.error("The Languages section failed", error);
  }

  override render() {
    return this.state.failed ? <LoadFailed /> : this.props.children;
  }
}
