import Grid from "@mui/material/Grid";
import { observer } from "mobx-react-lite";
import React from "react";
import { flushSync } from "react-dom";
import { useTranslation } from "react-i18next";
import ExpandCollapseIcon from "../../../components/ExpandCollapseIcon";
import IconButtonWithTooltip from "../../../components/IconButtonWithTooltip";
import useUiPreference, { PREFERENCES } from "../../../hooks/api/useUiPreference";
import useViewportDimensions from "../../../hooks/browser/useViewportDimensions";
import useStores from "../../../stores/use-stores";

/**
 * The main Inventory UI is divided into two column on large viewports and a
 * single column on smaller viewports, such as mobile devices. This module
 * implements the logic that determines how these two panels are rendered.
 */

/**
 * When using a device with a wide viewport, the user has the option to hide
 * the right panel so that they can view the table of search results with
 * sufficient room to compare several columns of data. This context wraps the
 * whole component tree inside of the Layout2x1 component (the default export
 * of this module) but is not exported and thus is hidden from all those
 * components.
 */
const UserHiddenRightPanelContext = React.createContext<{
  userHiddenRightPanel: boolean;
  setUserHiddenRightPanel: (value: boolean) => void;
}>({ userHiddenRightPanel: false, setUserHiddenRightPanel: () => {} });

/**
 * If the UI is to be rendered with a single column -- either because the
 * browser's viewport isn't sufficiently wide enough or because they have opted
 * to hide the right panel on wider viewports -- then this custom hook returns
 * true.
 *
 * It is through this hook that the all of the components within the layout can
 * access the state managed by the UserHiddenRightPanelContext. All of these
 * components shouldn't care whether the UI is in single column mode because of
 * a small viewport or because the user has opted to hide the right panel, as
 * they can only determine whether the value is true or false; not why.
 */
export function useIsSingleColumnLayout(): boolean {
  const { isViewportSmall } = useViewportDimensions();
  const { userHiddenRightPanel } = React.useContext(UserHiddenRightPanelContext);
  return isViewportSmall || userHiddenRightPanel;
}

const ShowRightPanelContext = React.createContext<(() => void) | null>(null);

/**
 * Returns a function that shows the right panel. When the layout has a single
 * column, the right panel replaces the left one, so focus moves into the right
 * panel; otherwise a keyboard user would be left focused on a hidden element.
 */
export function useShowRightPanel(): () => void {
  const { uiStore } = useStores();
  const showRightPanel = React.useContext(ShowRightPanelContext);
  return showRightPanel ?? (() => uiStore.setVisiblePanel("right"));
}

/**
 * This is the toggle for hiding the right panel. It is the only the component
 * that cares whether the single column mode is due to an insufficiently wide
 * viewport or because the user has opted to hide the right panel by tapping
 * it. As such, it is included as an additional export in this module, allowing
 * it to access the UserHiddenRightPanelContext without requiring that it be
 * exported to the whole codebase.
 */
export const RightPanelToggle = observer(() => {
  const { t } = useTranslation("inventory");
  const { userHiddenRightPanel, setUserHiddenRightPanel } = React.useContext(UserHiddenRightPanelContext);
  const { uiStore } = useStores();

  if (uiStore.isVerySmall || uiStore.isSmall) return null;
  return (
    <IconButtonWithTooltip
      onClick={() => {
        uiStore.setVisiblePanel("left");
        setUserHiddenRightPanel(!userHiddenRightPanel);
      }}
      sx={{ transform: "rotate(-90deg)", border: "2px solid" }}
      size="small"
      color="primary"
      icon={<ExpandCollapseIcon open={userHiddenRightPanel} />}
      title={userHiddenRightPanel ? t("layout.showRightPanel") : t("layout.hideRightPanel")}
    />
  );
});

type Layout2x1Args = {
  colRight: React.ReactNode;
  colLeft: React.ReactNode;
  isDialog?: boolean;
};

/*
 * Defines a responsive layout, where both panels are shown on larger devices,
 * but one panel is hidden on smaller ones (depending on viewport size).
 */
const Layout2x1 = observer((props: Layout2x1Args) => {
  const { uiStore } = useStores();
  const isSingleColumnLayout = useIsSingleColumnLayout();
  const hideLeftPanel = isSingleColumnLayout && uiStore.visiblePanel !== "left";
  const hideRightPanel = isSingleColumnLayout && uiStore.visiblePanel !== "right";
  // Ref: focus has to be moved into the right panel's DOM node when it replaces the left panel.
  const rightPanelRef = React.useRef<HTMLDivElement>(null);
  const showRightPanel = () => {
    if (!isSingleColumnLayout) {
      uiStore.setVisiblePanel("right");
      return;
    }
    // The panel must be rendered visible before it can take focus.
    flushSync(() => uiStore.setVisiblePanel("right"));
    rightPanelRef.current?.focus();
  };
  return (
    <ShowRightPanelContext.Provider value={showRightPanel}>
      <Grid
        container
        spacing={isSingleColumnLayout ? 0 : 1}
        sx={
          isSingleColumnLayout
            ? { width: "100%", height: "100%", p: 0 }
            : props.isDialog
              ? { height: "calc(100vh - 100px)", p: 0, width: "100%", m: 0 }
              : { p: 0, width: "100%", m: 0, height: "100%" }
        }
      >
        <Grid
          hidden={hideLeftPanel}
          sx={
            isSingleColumnLayout
              ? { height: "100%", flexDirection: "column", p: 1 }
              : {
                  position: "sticky",
                  top: 0,
                  p: "0px !important",
                  flexDirection: "column",
                  maxHeight: "100vh",
                  height: "100%",
                }
          }
          size={isSingleColumnLayout ? 12 : 5}
        >
          {props.colLeft}
        </Grid>
        <Grid
          ref={rightPanelRef}
          tabIndex={isSingleColumnLayout ? -1 : undefined}
          sx={{
            height: "100%",
            p: "0px !important",
            flexDirection: "column",
          }}
          hidden={hideRightPanel}
          size={isSingleColumnLayout ? 12 : 7}
        >
          {props.colRight}
        </Grid>
      </Grid>
    </ShowRightPanelContext.Provider>
  );
});

export default function Layout2x1Wrapper(props: Layout2x1Args): React.ReactNode {
  const [userHiddenRightPanel, setUserHiddenRightPanel] = useUiPreference(PREFERENCES.INVENTORY_HIDDEN_RIGHT_PANEL, {
    defaultValue: false,
  });
  return (
    <UserHiddenRightPanelContext.Provider value={{ userHiddenRightPanel, setUserHiddenRightPanel }}>
      <Layout2x1 {...props} />
    </UserHiddenRightPanelContext.Provider>
  );
}
