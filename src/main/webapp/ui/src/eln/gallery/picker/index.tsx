import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import { dialogClasses } from "@mui/material/Dialog";
import DialogActions from "@mui/material/DialogActions";
import { dialogContentClasses } from "@mui/material/DialogContent";
import Grow from "@mui/material/Grow";
import { paperClasses } from "@mui/material/Paper";
import { ThemeProvider, useTheme } from "@mui/material/styles";
import { observer } from "mobx-react-lite";
import React from "react";
import { useTranslation } from "react-i18next";
import { FilestoreLoginProvider } from "@/eln/gallery/components/FilestoreLoginDialog";
import createAccentedTheme from "../../../accentedTheme";
import { ACCENT_COLOR } from "../../../assets/branding/rspace/gallery";
import AppBar from "../../../components/AppBar";
import SidebarToggle from "../../../components/AppBar/SidebarToggle";
import { Dialog } from "../../../components/DialogBoundary";
import ValidatingSubmitButton from "../../../components/ValidatingSubmitButton";
import useUiPreference, { PREFERENCES } from "../../../hooks/api/useUiPreference";
import useViewportDimensions from "../../../hooks/browser/useViewportDimensions";
import { DisableDragAndDropByDefault } from "../../../hooks/ui/useFileImportDragAndDrop";
import Result from "../../../util/result";
import type RsSet from "../../../util/set";
import type { GallerySection } from "../common";
import { CallableAsposePreview } from "../components/CallableAsposePreview";
import { CallableImagePreview } from "../components/CallableImagePreview";
import { CallablePdfPreview } from "../components/CallablePdfPreview";
import { CallableSnapGenePreview } from "../components/CallableSnapGenePreview";
import { CallableSnippetPreview } from "../components/CallableSnippetPreview";
import { CLOSED_MOBILE_INFO_PANEL_HEIGHT } from "../components/InfoPanel";
import MainPanel from "../components/MainPanel";
import OpenFolderProvider from "../components/OpenFolderProvider";
import Sidebar from "../components/Sidebar";
import { type GalleryFile, useGalleryListing } from "../useGalleryListing";
import { GallerySelection, useGallerySelection } from "../useGallerySelection";
import usePickerSection from "./usePickerSection";

const Picker = observer(
  ({
    open,
    onClose,
    onSubmit,
    validateSelection,
    onlySection,
  }: {
    open: boolean;
    onClose: () => void;
    onSubmit: (selection: RsSet<GalleryFile>) => void;
    validateSelection: (file: GalleryFile) => Result<null>;
    onlySection?: GallerySection;
  }) => {
    const sidebarId = React.useId();
    const viewport = useViewportDimensions();
    const selection = useGallerySelection();
    const { t } = useTranslation("common");
    const theme = useTheme();
    // Float the info panel above this dialog, but keep its menus/dialogs above
    // the panel: drawer just over the dialog, modal just over the drawer.
    const raisedZIndexTheme = React.useMemo(
      () => ({
        ...theme,
        zIndex: { ...theme.zIndex, drawer: theme.zIndex.modal + 1, modal: theme.zIndex.modal + 2 },
      }),
      [theme],
    );
    const [appliedSearchTerm, setAppliedSearchTerm] = React.useState("");
    const [orderBy, setOrderBy] = useUiPreference<"name" | "modificationDate">(PREFERENCES.GALLERY_SORT_BY, {
      defaultValue: "modificationDate",
    });
    const [sortOrder, setSortOrder] = useUiPreference<"DESC" | "ASC">(PREFERENCES.GALLERY_SORT_ORDER, {
      defaultValue: "DESC",
    });
    const [selectedSection, setSelectedSection] = usePickerSection(onlySection);
    const [largerViewportSidebarOpenState, setLargerViewportSidebarOpenState] = useUiPreference<boolean>(
      PREFERENCES.GALLERY_SIDEBAR_OPEN,
      {
        defaultValue: true,
      },
    );
    const [smallViewportSidebarOpenState, setSmallViewportSidebarOpenState] = React.useState(false);
    /*
     * On the Gallery page, the sidebar is open on any viewport size that
     * isn't small -- on the smaller viewport sizes the sidebar is floating
     * instead of being persistent. However, in the picker dialog there is
     * less space than on the main page as the dialog isn't fullscreen and on
     * the medium size we run into there not being enough horizontal space to
     * properly display the info panel. As such, initially the sidebar is
     * closed. The user can open it if they wish but at least we initially
     * present everything with enough space.
     */
    const drawerOpen = viewport.isViewportLarge ? largerViewportSidebarOpenState : smallViewportSidebarOpenState;
    const setDrawerOpen = viewport.isViewportLarge
      ? setLargerViewportSidebarOpenState
      : setSmallViewportSidebarOpenState;
    const [path, setPath] = React.useState<ReadonlyArray<GalleryFile>>([]);
    const listingOf = React.useMemo(
      () => ({
        tag: "section" as const,
        section: selectedSection,
        path,
      }),
      [selectedSection, path],
    );
    /*
     * Each opening of the picker gets its own number, so that previews still
     * loading when the picker closes do not open afterwards, even if the
     * picker has been opened again by then.
     */
    const [opening, setOpening] = React.useState({ open, number: 0 });
    if (opening.open !== open) setOpening({ open, number: opening.number + 1 });
    const { galleryListing, folderId, refreshListing, releaseDownloads } = useGalleryListing({
      listingOf,
      searchTerm: appliedSearchTerm,
      orderBy,
      sortOrder,
      withoutCreateMenu: onlySection !== undefined,
    });
    return (
      <CallableImagePreview scope={opening.number}>
        <CallablePdfPreview scope={opening.number}>
          <CallableAsposePreview>
            <CallableSnippetPreview>
              <OpenFolderProvider setPath={setPath}>
                <Dialog
                  maxWidth="xl"
                  fullWidth
                  open={open}
                  onClose={onClose}
                  fullScreen={viewport.isViewportSmall}
                  sx={(theme) => ({
                    height: {
                      xs: selection.size > 0 ? `calc(100% - ${CLOSED_MOBILE_INFO_PANEL_HEIGHT}px) !important` : "100%",
                      md: "unset",
                    },
                    [`& .${dialogClasses.container} > .${paperClasses.root}`]: {
                      height: "calc(100% - 32px)",
                      [theme.breakpoints.down("md")]: {
                        height: "100%",
                        borderRadius: 0,
                      },
                    },
                    [`& .${dialogContentClasses.root}`]: {
                      width: "100%",
                      height: "calc(100% - 52px)",
                      overflowY: "unset",
                      padding: theme.spacing(1.5, 2),
                    },
                  })}
                  slotProps={{
                    paper: {
                      "aria-label": t("appBar.sections.gallery.title"),
                    },
                    transition: {
                      // the TinyMCE plugin closes the picker without unmounting it
                      onExited: releaseDownloads,
                      timeout: window.matchMedia("(prefers-reduced-motion: reduce)").matches ? 0 : 300,
                      easing: "ease-in-out",
                      style: {
                        transformOrigin: "center 70%",
                      },
                    },
                  }}
                  slots={{
                    transition: Grow,
                  }}
                >
                  <AppBar
                    variant="dialog"
                    currentPage={t("appBar.sections.gallery.title")}
                    sidebarToggle={
                      <SidebarToggle setSidebarOpen={setDrawerOpen} sidebarOpen={drawerOpen} sidebarId={sidebarId} />
                    }
                    accessibilityTips={{
                      supportsHighContrastMode: true,
                      supportsReducedMotion: true,
                      supports2xZoom: true,
                    }}
                  />
                  <ThemeProvider theme={raisedZIndexTheme}>
                    <Box
                      sx={{
                        display: "flex",
                        height: "calc(100% - 48px)",
                      }}
                    >
                      <Sidebar
                        selectedSection={selectedSection}
                        setSelectedSection={(mediaType) => {
                          setSelectedSection(mediaType);
                          setPath([]);
                          setAppliedSearchTerm("");
                        }}
                        drawerOpen={drawerOpen}
                        setDrawerOpen={setDrawerOpen}
                        folderId={folderId}
                        path={path}
                        refreshListing={refreshListing}
                        id={sidebarId}
                        onlySection={onlySection}
                      />
                      <Box
                        sx={{
                          height: "100%",
                          display: "flex",
                          flexDirection: "column",
                          flexGrow: 1,
                          width: "calc(100% - 200px)",
                        }}
                      >
                        <CallableSnapGenePreview>
                          <MainPanel
                            selectedSection={selectedSection}
                            path={path}
                            setSelectedSection={(mediaType) => {
                              setSelectedSection(mediaType);
                              setPath([]);
                              setAppliedSearchTerm("");
                            }}
                            galleryListing={galleryListing}
                            folderId={folderId}
                            refreshListing={refreshListing}
                            sortOrder={sortOrder}
                            orderBy={orderBy}
                            setSortOrder={setSortOrder}
                            setOrderBy={setOrderBy}
                            appliedSearchTerm={appliedSearchTerm}
                            setAppliedSearchTerm={setAppliedSearchTerm}
                          />
                        </CallableSnapGenePreview>
                        <DialogActions>
                          <Button onClick={() => onClose()}>{t("actions.cancel")}</Button>
                          <ValidatingSubmitButton
                            validationResult={
                              selection.size > 0
                                ? Result.all(...selection.asSet().map(validateSelection)).map(() => null)
                                : Result.Error([new Error(t("galleryPicker.selectionRequired"))])
                            }
                            loading={false}
                            onClick={() => {
                              onSubmit(selection.asSet());
                            }}
                          >
                            {t("actions.add")}
                          </ValidatingSubmitButton>
                        </DialogActions>
                      </Box>
                    </Box>
                  </ThemeProvider>
                </Dialog>
              </OpenFolderProvider>
            </CallableSnippetPreview>
          </CallableAsposePreview>
        </CallablePdfPreview>
      </CallableImagePreview>
    );
  },
);

/**
 * This component allows other parts of the product to present an interface for
 * the user to pick a number of Gallery files
 */
export default function Wrapper({
  open,
  onClose,
  onSubmit,
  onlyAllowSingleSelection,
  validateSelection = () => Result.Ok(null),
  onlySection,
}: {
  open: boolean;
  onClose: () => void;
  onSubmit: (selection: RsSet<GalleryFile>) => void;
  onlyAllowSingleSelection?: boolean;
  validateSelection?: (file: GalleryFile) => Result<null>;
  /** Shows this section alone, with no Create menu, and leaves the section the user last chose alone. */
  onlySection?: GallerySection;
}): React.ReactNode {
  return (
    <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
      <FilestoreLoginProvider>
        <GallerySelection onlyAllowSingleSelection={onlyAllowSingleSelection}>
          <DisableDragAndDropByDefault>
            <Picker
              open={open}
              onClose={onClose}
              onSubmit={onSubmit}
              validateSelection={validateSelection}
              onlySection={onlySection}
            />
          </DisableDragAndDropByDefault>
        </GallerySelection>
      </FilestoreLoginProvider>
    </ThemeProvider>
  );
}
