import EmailIcon from "@mui/icons-material/Email";
import HelpIcon from "@mui/icons-material/Help";
import Box from "@mui/material/Box";
import CircularProgress from "@mui/material/CircularProgress";
import Divider from "@mui/material/Divider";
import ListItemIcon from "@mui/material/ListItemIcon";
import ListItemText from "@mui/material/ListItemText";
import MenuItem from "@mui/material/MenuItem";
import { observer } from "mobx-react-lite";
import React, { useContext, useEffect, useId, useRef, useSyncExternalStore } from "react";
import { useTranslation } from "react-i18next";
import useUiNavigationData from "@/components/AppBar/useUiNavigationData";
import {
  clearSupportEmailOffer,
  getLighthouseStatus,
  loadLighthouse,
  loadLivechatSettings,
  SUPPORT_EMAIL_URL,
  setSupportEmailOffer,
  subscribeToLighthouse,
} from "@/components/Help/lighthouse";
import IconButtonWithTooltip from "@/components/IconButtonWithTooltip";
import AnalyticsContext from "../../stores/contexts/Analytics";
import { Menu } from "../DialogBoundary";

// Fallback destination when the external Lighthouse help widget fails to load.
const RSPACE_DOCS_URL = "https://researchspace.helpdocs.io";

/**
 * Displays the HelpDocs popup window.
 */
function HelpDocs() {
  const { t } = useTranslation("common");
  const uiNavigationData = useUiNavigationData();
  const analyticsContext = useContext(AnalyticsContext);
  const { trackEvent } = analyticsContext;

  const menuId = useId();
  const menuOpenButtonId = useId();

  const lighthouseStatus = useSyncExternalStore(subscribeToLighthouse, getLighthouseStatus);
  const lighthouseFailed = lighthouseStatus === "failed";
  const helpButton = useRef<HTMLElement | null>(null);

  const [anchorEl, setAnchorEl] = React.useState<null | HTMLElement>(null);
  const open = Boolean(anchorEl);
  /*
   * Fixed when the menu opens, so a widget that becomes ready while the menu
   * is open does not replace a link the user may already be focused on.
   */
  const [docsAsLink, setDocsAsLink] = React.useState(false);
  const [offersEmail, setOffersEmail] = React.useState(false);

  const hasExtraHelpLinks = uiNavigationData.tag === "success" && uiNavigationData.value.extraHelpLinks.length > 0;
  const showsMenu = hasExtraHelpLinks || lighthouseFailed;

  const openMenu = (anchor: HTMLElement | null, { offerEmail }: { offerEmail: boolean }) => {
    setDocsAsLink(getLighthouseStatus() === "failed");
    setOffersEmail(offerEmail);
    setAnchorEl(anchor);
  };

  const offerSupportEmail = useRef(() => {
    openMenu(helpButton.current, { offerEmail: true });
  });

  useEffect(() => {
    loadLivechatSettings();
    const handler = offerSupportEmail.current;
    return () => {
      clearSupportEmailOffer(handler);
    };
  }, []);

  /*
   * The Lighthouse widget is an external script that can be blocked or fail to
   * load. Opening a new tab once that becomes clear would no longer count as a
   * user action, so the help menu opens instead with the documentation entry
   * as an ordinary link to the documentation site.
   */
  const showLighthouse = async () => {
    trackEvent("NeedHelpClicked");
    try {
      await loadLighthouse({
        contact_button: t("helpDocs.chatWithUs"),
        search_placeholder: t("helpDocs.searchPlaceholder"),
        view_all: t("helpDocs.viewAllArticles"),
        suggested_articles: t("helpDocs.suggestedArticles"),
      });
      setSupportEmailOffer(offerSupportEmail.current);
      // To show Lighthouse panel, Lighthouse button must be shown first
      window.Lighthouse.showButton();
      window.Lighthouse.show();
    } catch (e) {
      console.warn("Falling back to the documentation site", e);
      openMenu(helpButton.current, { offerEmail: false });
    }
  };

  const handleMenuButtonClick = (event: React.MouseEvent<HTMLElement>) => {
    helpButton.current = event.currentTarget;
    if (lighthouseStatus === "loading") return;
    if (!showsMenu) {
      void showLighthouse();
      return;
    }

    openMenu(event.currentTarget, { offerEmail: false });
  };

  const handleMenuClose = () => {
    setAnchorEl(null);
  };

  const handleHelpButtonClicked = () => {
    handleMenuClose();
    void showLighthouse();
  };

  const documentationLabel = (
    <>
      <ListItemIcon>
        <Box
          component="img"
          sx={{ height: 24, width: 24 }}
          alt={t("helpDocs.rspaceAlt")}
          src="/images/icons/rspaceIcon2.svg"
        />
      </ListItemIcon>
      <ListItemText>{t("helpDocs.documentation")}</ListItemText>
    </>
  );

  return (
    <div>
      <IconButtonWithTooltip
        id={menuOpenButtonId}
        size="small"
        onClick={handleMenuButtonClick}
        icon={lighthouseStatus === "loading" ? <CircularProgress size={24} color="inherit" /> : <HelpIcon />}
        aria-busy={lighthouseStatus === "loading"}
        title={t("helpDocs.openHelp")}
        aria-controls={open ? menuId : undefined}
        aria-haspopup={showsMenu ? "menu" : undefined}
        aria-expanded={open ? "true" : undefined}
      />
      <Menu
        id={menuId}
        aria-labelledby={menuOpenButtonId}
        anchorEl={anchorEl}
        open={open}
        onClose={handleMenuClose}
        anchorOrigin={{
          vertical: "top",
          horizontal: "left",
        }}
        transformOrigin={{
          vertical: "top",
          horizontal: "left",
        }}
      >
        {offersEmail && (
          <MenuItem component="a" href={SUPPORT_EMAIL_URL} target="_blank" rel="noreferrer" onClick={handleMenuClose}>
            <ListItemIcon>
              <EmailIcon />
            </ListItemIcon>
            <ListItemText>{t("helpDocs.emailSupport")}</ListItemText>
          </MenuItem>
        )}
        {hasExtraHelpLinks &&
          uiNavigationData.value.extraHelpLinks.map(({ label, url }) => (
            <MenuItem key={`${label}${url}`} component="a" href={url} rel="noreferrer">
              <ListItemIcon> </ListItemIcon>
              <ListItemText>{label}</ListItemText>
            </MenuItem>
          ))}
        {hasExtraHelpLinks && <Divider />}
        {docsAsLink ? (
          <MenuItem component="a" href={RSPACE_DOCS_URL} target="_blank" rel="noreferrer" onClick={handleMenuClose}>
            {documentationLabel}
          </MenuItem>
        ) : (
          <MenuItem onClick={handleHelpButtonClicked}>{documentationLabel}</MenuItem>
        )}
      </Menu>
    </div>
  );
}

/**
 * This is component that when the provided Action component is clicked, it
 * opens a popup window that displays the RSpace help documentation. This
 * allows us to centralise the logic for initialising the Lighthouse help
 * widget and the Intercom chat widget.
 */
export default observer(HelpDocs);
