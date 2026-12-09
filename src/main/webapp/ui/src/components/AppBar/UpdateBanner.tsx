import Alert from "@mui/material/Alert";
import React from "react";
import { useTranslation } from "react-i18next";
import TransRichText from "@/modules/common/i18n/TransRichText";

// Same key and plain-string value as the banner the web server used to inject, so earlier dismissals still count.
const DISMISSED_VERSION_KEY = "rspaceBannerClosed";

/**
 * Tells the user which RSpace version the server now runs, until they close
 * it; closing it hides it until the next version.
 */
export default function UpdateBanner({ version }: { version: string }): React.ReactNode {
  const { t } = useTranslation("common");
  const [dismissed, setDismissed] = React.useState(
    () => window.localStorage.getItem(DISMISSED_VERSION_KEY) === version,
  );
  if (dismissed) return null;
  return (
    <Alert
      severity="success"
      // A polite status, not an alert: it would otherwise be announced on every page load.
      role="status"
      closeText={t("appBar.updateBanner.close")}
      onClose={() => {
        window.localStorage.setItem(DISMISSED_VERSION_KEY, version);
        setDismissed(true);
      }}
      sx={{ borderRadius: 0 }}
    >
      <TransRichText i18nKey="common:appBar.updateBanner.message" values={{ version }} />
    </Alert>
  );
}
