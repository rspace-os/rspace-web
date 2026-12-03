import { ThemeProvider } from "@mui/material/styles";
import { observer } from "mobx-react-lite";
import type React from "react";
import { MuiLanguageChoice } from "@/modules/common/language/MuiLanguageMenu";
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
  // Read here, not in the function child: MuiLanguageChoice calls that outside this observer's render.
  const sidebarOpen = uiStore.sidebarOpen;

  const handleToggleOpen = () => {
    uiStore.toggleSidebar();
  };

  return (
    <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
      <MuiLanguageChoice>
        {(languageMenu) => (
          <AppBar
            variant="page"
            currentPage="inventory"
            ambientI18n
            sidebarToggle={
              <SidebarToggle sidebarId={sidebarId} setSidebarOpen={handleToggleOpen} sidebarOpen={sidebarOpen} />
            }
            accessibilityTips={{
              supportsHighContrastMode: true,
              supports2xZoom: true,
              supportsSkipToContent: true,
            }}
            languageMenu={languageMenu}
          />
        )}
      </MuiLanguageChoice>
    </ThemeProvider>
  );
}

export default observer(Header);
