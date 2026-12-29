import Box from "@mui/material/Box";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import RSpaceThemeProvider from "@/components/RSpaceThemeProvider";
import BaseToolbar from "../components/BaseToolbar";
import TreeSort from "../components/TreeSort";
import i18n from "../modules/common/i18n";
import materialTheme from "../theme";

/**
 * Toolbar shown above the file tree browser.
 */
export default function FileTreeToolbar() {
  /**
   * Content rendered inside the toolbar chrome.
   */
  function content() {
    return (
      <Box sx={{ display: "flex", width: "100%" }}>
        <TreeSort justifyContent="flex-start" selectPaddingLeft={5} />
        <Box
          component="ul"
          sx={{
            position: "absolute",
            right: 0,
            height: "100%",
            top: 0,
            margin: 0,
            display: "flex",
            alignItems: "center",
            color: "white",
            listStyle: "none",
            padding: "0px 5px",
          }}
        >
          <li>
            <Box
              component="button"
              type="button"
              id="hideFileTreeSmall"
              title={i18n.t("common:toolbar.hideTreeBrowser")}
              data-test-id="hide-tree"
              aria-label={i18n.t("common:toolbar.hideTreeBrowser")}
              sx={{
                color: "white",
                fontSize: "18px",
                background: "transparent",
                border: 0,
                padding: 0,
                cursor: "pointer",
              }}
            >
              <span className="glyphicon glyphicon-menu-right"></span>
            </Box>
          </li>
        </Box>
      </Box>
    );
  }

  return (
    <StyledEngineProvider injectFirst enableCssLayer>
      <RSpaceThemeProvider theme={materialTheme}>
        <BaseToolbar content={content()} />
      </RSpaceThemeProvider>
    </StyledEngineProvider>
  );
}
