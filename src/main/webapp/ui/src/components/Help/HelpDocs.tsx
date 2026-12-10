import { Intercom } from "@intercom/messenger-js-sdk";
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
import axios from "@/common/axios";
import useUiNavigationData from "@/components/AppBar/useUiNavigationData";
import {
  getLighthouseStatus,
  loadLighthouse,
  setLivechatEnabled,
  subscribeToLighthouse,
} from "@/components/Help/lighthouse";
import IconButtonWithTooltip from "@/components/IconButtonWithTooltip";
import AnalyticsContext from "../../stores/contexts/Analytics";
import { Menu } from "../DialogBoundary";

const ONE_MINUTE_IN_MS = 60 * 60 * 1000;

// Fallback destination when the external Lighthouse help widget fails to load.
const RSPACE_DOCS_URL = "https://researchspace.helpdocs.io";

/**
 * Displays the HelpDocs popup window.
 */
function HelpDocs() {
  const { t } = useTranslation("common");
  const uiNavigationData = useUiNavigationData();
  const api = useRef(
    axios.create({
      baseURL: "/session/ajax",
      timeout: ONE_MINUTE_IN_MS,
    }),
  );
  const analyticsContext = useContext(AnalyticsContext);
  const { trackEvent } = analyticsContext;

  const menuId = useId();
  const menuOpenButtonId = useId();

  const lighthouseStatus = useSyncExternalStore(subscribeToLighthouse, getLighthouseStatus);
  const lighthouseFailed = lighthouseStatus === "failed";
  const helpButton = useRef<HTMLElement | null>(null);

  const [anchorEl, setAnchorEl] = React.useState<null | HTMLElement>(null);
  const open = Boolean(anchorEl);

  const hasExtraHelpLinks = uiNavigationData.tag === "success" && uiNavigationData.value.extraHelpLinks.length > 0;
  const showsMenu = hasExtraHelpLinks || lighthouseFailed;

  useEffect(() => {
    void (async () => {
      try {
        const {
          data: { livechatEnabled, livechatServerKey, livechatUserId },
        } = await api.current.get<{
          livechatEnabled: boolean;
          livechatServerKey: string;
          livechatUserId: string;
        }>("/livechatProperties");
        if (livechatEnabled) {
          Intercom({
            app_id: livechatServerKey,
            user_id: livechatUserId,
            hide_default_launcher: true,
          });
        }
        setLivechatEnabled(Boolean(livechatEnabled));
      } catch (e) {
        console.warn("Could not load the live chat settings; contact requests will open an email", e);
        setLivechatEnabled(false);
      }
    })();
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
      // To show Lighthouse panel, Lighthouse button must be shown first
      window.Lighthouse.showButton();
      window.Lighthouse.show();
    } catch (e) {
      console.warn("Falling back to the documentation site", e);
      setAnchorEl(helpButton.current);
    }
  };

  const handleMenuButtonClick = (event: React.MouseEvent<HTMLElement>) => {
    helpButton.current = event.currentTarget;
    if (lighthouseStatus === "loading") return;
    if (!showsMenu) {
      void showLighthouse();
      return;
    }

    setAnchorEl(event.currentTarget);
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
        {hasExtraHelpLinks &&
          uiNavigationData.value.extraHelpLinks.map(({ label, url }) => (
            <MenuItem key={`${label}${url}`} component="a" href={url} rel="noreferrer">
              <ListItemIcon> </ListItemIcon>
              <ListItemText>{label}</ListItemText>
            </MenuItem>
          ))}
        {hasExtraHelpLinks && <Divider />}
        {lighthouseFailed ? (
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
