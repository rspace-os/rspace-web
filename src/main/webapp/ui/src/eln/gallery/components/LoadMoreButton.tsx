import Button from "@mui/material/Button";
import type React from "react";
import { useTranslation } from "react-i18next";

const SHOW_EARLIER_ITEMS = "data-show-earlier-items";

/**
 * Whether focus is still where pressing "Show earlier items" left it: on that
 * button, or nowhere because the button went once the first page arrived. Only
 * then should the listing move focus to the items it prepended; a user who has
 * moved on while the page loaded keeps their focus, even if they clicked
 * somewhere that cannot take it.
 */
export function focusIsOnShowEarlierItems(): boolean {
  const active = document.activeElement;
  if (active === null || active === document.body) return document.querySelector(`[${SHOW_EARLIER_ITEMS}]`) === null;
  return active.hasAttribute(SHOW_EARLIER_ITEMS);
}

/**
 * A simple button, styled for use in the gallery listing to load more items,
 * or, with `earlier`, the items before the first one shown.
 */
export default function LoadMoreButton({
  onClick,
  earlier = false,
}: {
  onClick: () => Promise<void>;
  earlier?: boolean;
}): React.ReactNode {
  const { t } = useTranslation("gallery");

  return (
    <Button
      onClick={() => void onClick()}
      {...(earlier ? { [SHOW_EARLIER_ITEMS]: "" } : {})}
      sx={{
        marginBottom: "16px",
        marginTop: "8px",
        marginRight: "auto",
        paddingLeft: "32px",
        paddingRight: "32px",
      }}
    >
      {earlier ? t("showEarlierItems") : t("loadMore")}
    </Button>
  );
}
