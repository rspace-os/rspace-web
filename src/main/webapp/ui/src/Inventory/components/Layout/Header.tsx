import { observer } from "mobx-react-lite";
import type React from "react";
import RSpaceThemeProvider from "@/components/RSpaceThemeProvider";
import createAccentedTheme from "../../../accentedTheme";
import { ACCENT_COLOR } from "../../../assets/branding/rspace/inventory";
import AppBar from "../../../components/AppBar";
import SidebarToggle from "../../../components/AppBar/SidebarToggle";
import useStores from "../../../stores/use-stores";

type HeaderArgs = {
  sidebarId: string;
};

function Header({ sidebarId }: HeaderArgs): React.ReactNode {
  const { uiStore } = useStores();

  const handleToggleOpen = () => {
    uiStore.toggleSidebar();
  };

  return (
    <RSpaceThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
      <AppBar
        variant="page"
        currentPage="inventory"
        ambientI18n
        sidebarToggle={
          <SidebarToggle sidebarId={sidebarId} setSidebarOpen={handleToggleOpen} sidebarOpen={uiStore.sidebarOpen} />
        }
        accessibilityTips={{
          supportsHighContrastMode: true,
          supports2xZoom: true,
          supportsSkipToContent: true,
        }}
      />
    </RSpaceThemeProvider>
  );
}

export default observer(Header);
