import { CacheProvider } from "@emotion/react";
import Box from "@mui/material/Box";
import CssBaseline from "@mui/material/CssBaseline";
import Skeleton from "@mui/material/Skeleton";
import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import * as React from "react";
import { createRoot } from "react-dom/client";
import { createMuiCssLayerCache } from "@/components/MuiCssLayerProvider";
import { ensureApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import { MuiLanguageChoice } from "@/modules/common/language/MuiLanguageMenu";
import { color, currentPageKey } from "@/util/pageBranding";
import createAccentedTheme from "../accentedTheme";
import Analytics from "../components/Analytics";
import AppBar from "../components/AppBar";
import { DialogBoundary } from "../components/DialogBoundary";
import ErrorBoundary from "../components/ErrorBoundary";

const queryClient = new QueryClient();

// The Language entry calls API v2. An island on the same page may have installed the provider already.
ensureApiV2TokenProvider();

window.addEventListener("load", () => {
  /*
   * We append the app bar to the body to be outside of the wide margins on
   * many pages
   */
  const domContainer = document.createElement("div");
  domContainer.setAttribute("id", "app-bar");
  document.body?.insertBefore(domContainer, document.body.firstChild);

  /*
   * We use a shadow DOM so that the MUI styles to not leak
   */
  const shadow = domContainer.attachShadow({ mode: "open" });
  const wrapper = document.createElement("div");
  shadow.appendChild(wrapper);

  const cache = createMuiCssLayerCache({
    key: "css",
    prepend: true,
    container: shadow,
  });

  const root = createRoot(wrapper);
  const pageColor = color(currentPageKey());
  root.render(
    <React.StrictMode>
      <CacheProvider value={cache}>
        <QueryClientProvider client={queryClient}>
          <Analytics>
            <ErrorBoundary>
              <CssBaseline />
              <meta
                name="theme-color"
                content={`hsl(${pageColor.background.hue}, ${pageColor.background.saturation}%, ${pageColor.background.lightness}%)`}
              />
              <ThemeProvider theme={createAccentedTheme(pageColor)}>
                <Box sx={{ fontSize: "1rem", lineHeight: "1.5" }}>
                  {/*
                   * We use a DialogBoundary to keep the menu inside the shadow DOM
                   */}
                  <DialogBoundary>
                    {/* Shared with the alert under the bar, as the app bar's own I18nRoot would be. */}
                    <I18nRoot
                      namespaces={["common", "about"]}
                      fallback={<Skeleton variant="rectangular" height={48} />}
                    >
                      <MuiLanguageChoice>
                        {(languageMenu) => (
                          <AppBar
                            variant="page"
                            currentPage={currentPageKey()}
                            accessibilityTips={{}}
                            ambientI18n
                            languageMenu={languageMenu}
                          />
                        )}
                      </MuiLanguageChoice>
                    </I18nRoot>
                  </DialogBoundary>
                </Box>
                <Box sx={{ height: "30px" }}></Box>
              </ThemeProvider>
            </ErrorBoundary>
          </Analytics>
        </QueryClientProvider>
      </CacheProvider>
    </React.StrictMode>,
  );
});
