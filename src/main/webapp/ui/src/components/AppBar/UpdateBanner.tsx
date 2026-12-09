import Box from "@mui/material/Box";
import React from "react";
import { useTranslation } from "react-i18next";
import TransRichText from "@/modules/common/i18n/TransRichText";

// Same key and plain-string value as the banner the web server used to inject, so earlier dismissals still count.
const DISMISSED_VERSION_KEY = "rspaceBannerClosed";

// Storage can be blocked by browser settings; the banner then shows on each page load.
function getDismissedVersion(): string | null {
  try {
    return window.localStorage.getItem(DISMISSED_VERSION_KEY);
  } catch {
    return null;
  }
}

function saveDismissedVersion(version: string): void {
  try {
    window.localStorage.setItem(DISMISSED_VERSION_KEY, version);
  } catch {
    // Closing still hides the banner on this page.
  }
}

export default function UpdateBanner({ version }: { version: string }): React.ReactNode {
  const { t } = useTranslation("common");
  const [dismissed, setDismissed] = React.useState(() => getDismissedVersion() === version);
  if (dismissed) return null;
  return (
    // Same look as the banner the web server used to inject.
    <Box
      role="status"
      sx={{
        position: "relative",
        bgcolor: "#a8ecaf",
        color: "#333",
        textAlign: "center",
        p: "12px 40px 12px 12px",
        fontWeight: "bold",
        fontSize: "14px",
        lineHeight: 1.4,
        // !important to beat the theme's own !important link colour.
        "& a": { color: "blue !important", textDecorationColor: "currentColor" },
      }}
    >
      <Box
        component="button"
        type="button"
        aria-label={t("appBar.updateBanner.close")}
        onClick={() => {
          saveDismissedVersion(version);
          setDismissed(true);
        }}
        sx={{
          position: "absolute",
          right: "10px",
          top: "6px",
          cursor: "pointer",
          fontWeight: "bold",
          border: "none",
          background: "transparent",
          fontSize: "18px",
          "&::before": { content: '"X"' },
        }}
      />
      <TransRichText i18nKey="common:appBar.updateBanner.message" values={{ version }} />
    </Box>
  );
}
