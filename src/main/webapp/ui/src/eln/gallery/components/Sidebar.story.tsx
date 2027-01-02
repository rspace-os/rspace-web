import Button from "@mui/material/Button";
import CssBaseline from "@mui/material/CssBaseline";
import MenuItem from "@mui/material/MenuItem";
import { type Theme, ThemeProvider } from "@mui/material/styles";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import React from "react";
import { useTranslation } from "react-i18next";
import { BrowserRouter } from "react-router";
import createAccentedTheme from "@/accentedTheme";
import Alerts from "@/components/Alerts/Alerts";
import Analytics from "@/components/Analytics";
import ErrorBoundary from "@/components/ErrorBoundary";
import { LandmarksProvider } from "@/components/LandmarksContext";
import DmpImportDialogs, { type DmpImportTarget } from "@/eln-dmp-integration/DmpImportDialogs";
import { UiPreferences } from "@/hooks/api/useUiPreference";
import { DisableDragAndDropByDefault } from "@/hooks/ui/useFileImportDragAndDrop";
import { ACCENT_COLOR } from "../../../assets/branding/rspace/gallery";
import type { GallerySection } from "../common";
import { dummyId, Filestore, type GalleryFile, type Id } from "../useGalleryListing";
import Sidebar from "./Sidebar";
import SidebarCreateMenu from "./SidebarCreateMenu";

function GalleryTheme({ children }: { children: React.ReactNode }): React.ReactNode {
  return (
    <StyledEngineProvider injectFirst>
      <CssBaseline />
      <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>{children}</ThemeProvider>
    </StyledEngineProvider>
  );
}

/**
 * The one client these stories render with. Anything that renders them more
 * than once must call `queryClient.clear()` between renders, or a cached
 * response from the first will still be there for the second.
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: false,
    },
  },
});

function SidebarStory({
  folderId,
  path,
  onlySection,
  selectedSection = onlySection ?? "Images",
}: {
  folderId: Id;
  path: ReadonlyArray<GalleryFile> | null;
  onlySection?: GallerySection;
  selectedSection?: GallerySection;
}): React.ReactNode {
  return (
    <React.StrictMode>
      <ErrorBoundary>
        <BrowserRouter>
          <GalleryTheme>
            <QueryClientProvider client={queryClient}>
              <Analytics>
                <UiPreferences>
                  <DisableDragAndDropByDefault>
                    <Alerts>
                      <LandmarksProvider>
                        <Sidebar
                          selectedSection={selectedSection}
                          onlySection={onlySection}
                          setSelectedSection={() => {}}
                          drawerOpen={true}
                          setDrawerOpen={() => {}}
                          folderId={{ tag: "success", value: folderId }}
                          path={path}
                          refreshListing={() => Promise.resolve()}
                          id="1"
                        />
                      </LandmarksProvider>
                    </Alerts>
                  </DisableDragAndDropByDefault>
                </UiPreferences>
              </Analytics>
            </QueryClientProvider>
          </GalleryTheme>
        </BrowserRouter>
      </ErrorBoundary>
    </React.StrictMode>
  );
}

export function CreateMenuStory(): React.ReactNode {
  const [anchorEl, setAnchorEl] = React.useState<HTMLElement | null>(null);
  const { t } = useTranslation(["common", "apps"]);
  return (
    <GalleryTheme>
      <Button onClick={(event) => setAnchorEl(event.currentTarget)}>{t("common:actions.create")}</Button>
      <SidebarCreateMenu anchorEl={anchorEl} onClose={() => setAnchorEl(null)}>
        <MenuItem>{t("apps:dmpIntegrations.dmptool")}</MenuItem>
      </SidebarCreateMenu>
    </GalleryTheme>
  );
}

export function DMPToolCreateMenuStory({ isPicker }: { isPicker: boolean }): React.ReactNode {
  const [anchorEl, setAnchorEl] = React.useState<HTMLElement | null>(null);
  const [dmpTarget, setDmpTarget] = React.useState<DmpImportTarget | null>(null);
  const { t } = useTranslation(["common", "apps"]);
  return (
    <BrowserRouter>
      <GalleryTheme>
        <UiPreferences>
          <Alerts>
            <ThemeProvider
              theme={(theme: Theme) =>
                isPicker
                  ? {
                      ...theme,
                      zIndex: { ...theme.zIndex, drawer: theme.zIndex.modal + 1, modal: theme.zIndex.modal + 2 },
                    }
                  : theme
              }
            >
              <Button onClick={(event) => setAnchorEl(event.currentTarget)}>{t("actions.create")}</Button>
              <SidebarCreateMenu anchorEl={anchorEl} onClose={() => setAnchorEl(null)}>
                <MenuItem onClick={() => setDmpTarget({ source: "dmptool" })}>
                  {t("apps:dmpIntegrations.dmptool")}
                </MenuItem>
              </SidebarCreateMenu>
              {/* Match Sidebar by rendering the dialog outside the menu. */}
              <DmpImportDialogs
                target={dmpTarget}
                onImport={() => {}}
                onClose={() => {
                  setDmpTarget(null);
                  setAnchorEl(null);
                }}
              />
            </ThemeProvider>
          </Alerts>
        </UiPreferences>
      </GalleryTheme>
    </BrowserRouter>
  );
}

export function DefaultSidebar(): React.ReactNode {
  return <SidebarStory folderId={dummyId()} path={null} />;
}

/** Sidebar of a picker that allows the Filestores section alone. */
export function FilestoresOnlySidebar(): React.ReactNode {
  return <SidebarStory folderId={dummyId()} path={null} onlySection="NetworkFiles" />;
}

/** The list of filestores while the folder id is still that of the Gallery folder browsed before. */
export function FilestoresSectionSidebar(): React.ReactNode {
  return <SidebarStory folderId={dummyId()} path={[]} selectedSection="NetworkFiles" />;
}

/** Sidebar while browsing inside an S3 filestore root. */
export const S3_FILESTORE_ID = 42;
export function S3FilestoreSidebar({
  canWrite = true,
  directUploadEnabled = false,
}: {
  canWrite?: boolean;
  directUploadEnabled?: boolean;
}): React.ReactNode {
  const { t } = useTranslation("gallery");
  const filestore = new Filestore({
    id: S3_FILESTORE_ID,
    name: "my-bucket",
    filesystemId: 1,
    filesystemName: "s3",
    filesystemType: "S3",
    canWrite,
    directUploadEnabled,
    ownerName: t("unknownOwner"),
  });
  return <SidebarStory folderId={null} path={[filestore]} selectedSection="NetworkFiles" />;
}
