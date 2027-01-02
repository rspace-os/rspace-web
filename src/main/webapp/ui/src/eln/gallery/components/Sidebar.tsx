import AddIcon from "@mui/icons-material/Add";
import CreateNewFolderIcon from "@mui/icons-material/CreateNewFolder";
import DnsIcon from "@mui/icons-material/Dns";
import UploadFileIcon from "@mui/icons-material/UploadFile";
import Alert from "@mui/material/Alert";
import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import Dialog from "@mui/material/Dialog";
import DialogActions from "@mui/material/DialogActions";
import DialogContent from "@mui/material/DialogContent";
import DialogContentText from "@mui/material/DialogContentText";
import DialogTitle from "@mui/material/DialogTitle";
import Divider from "@mui/material/Divider";
import List from "@mui/material/List";
import { paperClasses } from "@mui/material/Paper";
import TextField from "@mui/material/TextField";
import { autorun } from "mobx";
import { observer } from "mobx-react-lite";
import React, { Suspense } from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import DmpImportDialogs, { DmpImportMenuSection, type DmpImportTarget } from "@/eln-dmp-integration/DmpImportDialogs";
import AccentMenuItem from "../../../components/AccentMenuItem";
import { Drawer } from "../../../components/DialogBoundary";
import DrawerTab from "../../../components/DrawerTab";
import EventBoundary from "../../../components/EventBoundary";
import { useLandmark } from "../../../components/LandmarksContext";
import ValidatingSubmitButton, { IsInvalid, IsValid } from "../../../components/ValidatingSubmitButton";
import { useDeploymentProperty } from "../../../hooks/api/useDeploymentProperty";
import useOauthToken from "../../../hooks/auth/useOauthToken";
import useViewportDimensions from "../../../hooks/browser/useViewportDimensions";
import useOneDimensionalRovingTabIndex from "../../../hooks/ui/useOneDimensionalRovingTabIndex";
import AnalyticsContext from "../../../stores/contexts/Analytics";
import * as FetchingData from "../../../util/fetchingData";
import * as Parsers from "../../../util/parsers";
import Result from "../../../util/result";
import { type GallerySection, gallerySectionIcon, translateGallerySectionLabel } from "../common";
import { useGalleryActions } from "../useGalleryActions";
import {
  asWritableS3Filestore,
  directUploadDestination,
  type GalleryFile,
  type Id,
  RemoteFile,
} from "../useGalleryListing";
import AddFilestoreDialog from "./AddFilestoreDialog";
import SidebarCreateMenu from "./SidebarCreateMenu";

const UploadMenuItem = ({
  folderId,
  path,
  onUploadComplete,
  onCancel,
  autoFocus,
  tabIndex,
}: {
  folderId: Result<Id>;
  /** The current breadcrumb path; the last entry is the open folder. */
  path: ReadonlyArray<GalleryFile> | null;
  onUploadComplete: () => void;
  onCancel: () => void;

  /*
   * These properties are dynamically added by the MUI Menu parent component
   */
  autoFocus?: boolean;
  tabIndex?: number;
}) => {
  const { uploadFiles, uploadFilesToFilestore } = useGalleryActions();
  const { t } = useTranslation("gallery");
  const inputRef = React.useRef<HTMLInputElement | null>(null);
  const { trackEvent } = React.useContext(AnalyticsContext);
  const destination = directUploadDestination(path?.[path.length - 1]);
  const upload: ((files: Array<File>) => Promise<void>) | null = destination?.canWrite
    ? (files) => uploadFilesToFilestore(destination.filestoreId, destination.folderPath, files)
    : folderId
        .map(
          (fId) => (files: Array<File>) => uploadFiles(fId, files).then(() => trackEvent("user:uploaded:file:gallery")),
        )
        .orElse(null);

  /*
   * This is necessary because React does not yet support the new cancel event
   * https://developer.mozilla.org/en-US/docs/Web/API/HTMLElement/cancel_event
   * https://github.com/facebook/react/issues/27858
   */
  React.useEffect(() => {
    const input = inputRef.current;
    input?.addEventListener("cancel", onCancel);
    return () => input?.removeEventListener("cancel", onCancel);
  }, [inputRef, onCancel]);
  return (
    <>
      <AccentMenuItem
        title={t("sidebar.uploadFiles")}
        avatar={<UploadFileIcon />}
        onKeyDown={(e: React.KeyboardEvent<HTMLButtonElement>) => {
          if (e.key === " ") inputRef.current?.click();
        }}
        onClick={() => {
          inputRef.current?.click();
        }}
        autoFocus={autoFocus}
        tabIndex={tabIndex}
        compact
        disabled={upload === null}
        subheader={destination && !destination.canWrite ? t("sidebar.noWriteAccess") : undefined}
      />
      {upload && (
        <input
          ref={inputRef}
          aria-label={t("sidebar.uploadFiles")}
          accept="*"
          hidden
          multiple
          onChange={({ target: { files } }) => {
            if (files === null) return;
            void upload([...files]).then(onUploadComplete);
          }}
          type="file"
        />
      )}
    </>
  );
};
const NewFolderMenuItem = ({
  folderId,
  path,
  onDialogClose,
  autoFocus,
  tabIndex,
}: {
  folderId: Result<Id>;
  /** The current breadcrumb path; path[0] is the filestore when browsing one, the last entry the open folder. */
  path: ReadonlyArray<GalleryFile> | null;
  onDialogClose: (success: boolean) => void;

  /*
   * These properties are dynamically added by the MUI Menu parent component
   */
  autoFocus?: boolean;
  tabIndex?: number;
}) => {
  const [open, setOpen] = React.useState(false);
  const [name, setName] = React.useState("");
  const { createFolder, createRemoteFolder } = useGalleryActions();

  // Inside an S3 filestore, folders are created via the filestore API (path-based), not the local endpoint.
  const s3Target = React.useMemo((): { filestoreId: number; parentPath: string } | null => {
    if (!path || path.length === 0) return null;
    const filestore = asWritableS3Filestore(path[0]);
    if (!filestore || filestore.id === null) return null;
    const openFolder = path[path.length - 1];
    const parentPath = openFolder instanceof RemoteFile ? openFolder.remotePath : "";
    return { filestoreId: filestore.id, parentPath };
  }, [path]);
  const [submitting, setSubmitting] = React.useState(false);
  const { trackEvent } = React.useContext(AnalyticsContext);
  const { t } = useTranslation(["gallery", "common"]);
  const inputRef = React.useRef<HTMLInputElement | null>(null);
  React.useEffect(() => {
    setTimeout(() => {
      if (open) inputRef.current?.focus();
    }, 100);
  }, [inputRef, open]);
  return (
    <>
      <EventBoundary>
        <Dialog
          open={open}
          onClose={() => {
            setOpen(false);
            onDialogClose(false);
          }}
        >
          <form /* onSubmit is handled by ValidatingSubmitButton */>
            <DialogTitle>{s3Target ? t("sidebar.createFilestoreFolder") : t("sidebar.createFolder")}</DialogTitle>
            <DialogContent>
              {s3Target && (
                <Alert severity="info" sx={{ mb: 2 }}>
                  {t("sidebar.s3FolderNote")}
                </Alert>
              )}
              <DialogContentText
                variant="body2"
                sx={{
                  mb: 2,
                }}
              >
                {t("sidebar.createFolderPrompt")}
              </DialogContentText>
              <TextField
                size="small"
                label={t("sidebar.createFolderLabel")}
                fullWidth
                onChange={({ target: { value } }) => setName(value)}
                slotProps={{
                  htmlInput: {
                    ref: inputRef,
                  },
                }}
              />
            </DialogContent>
            <DialogActions>
              <Button
                onClick={() => {
                  setName("");
                  setOpen(false);
                  onDialogClose(false);
                }}
              >
                {t("common:actions.cancel")}
              </Button>
              <ValidatingSubmitButton
                loading={submitting}
                validationResult={name.trim().length > 0 ? IsValid() : IsInvalid(t("sidebar.createFolderNameRequired"))}
                onClick={() => {
                  setSubmitting(true);
                  const create = s3Target
                    ? createRemoteFolder(s3Target.filestoreId, s3Target.parentPath, name)
                    : createFolder(folderId.elseThrow(), name);
                  void create
                    .then(() => {
                      onDialogClose(true);
                      trackEvent("user:create:folder:gallery");
                    })
                    .finally(() => {
                      setSubmitting(false);
                    });
                }}
              >
                {t("common:actions.create")}
              </ValidatingSubmitButton>
            </DialogActions>
          </form>
        </Dialog>
      </EventBoundary>
      <AccentMenuItem
        title={t("sidebar.createFolder")}
        avatar={<CreateNewFolderIcon />}
        onClick={() => {
          setOpen(true);
        }}
        autoFocus={autoFocus}
        tabIndex={tabIndex}
        aria-haspopup="dialog"
        compact
        disabled={folderId.isError && !s3Target}
      />
    </>
  );
};
const AddFilestoreMenuItem = ({
  onMenuClose,
  autoFocus,
  tabIndex,
}: {
  onMenuClose: (success: boolean) => void;
  /*
   * These properties are dynamically added by the MUI Menu parent component
   */
  autoFocus?: boolean;
  tabIndex?: number;
}) => {
  const filestoresEnabled = useDeploymentProperty("netfilestores.enabled");
  const { t } = useTranslation("gallery");
  const [open, setOpen] = React.useState(false);
  const [filesystems, setFilesystems] = React.useState<null | ReadonlyArray<{
    id: number;
    name: string;
    url: string;
  }>>(null);
  const { getToken } = useOauthToken();
  const api = React.useRef(
    (async () => {
      return axios.create({
        baseURL: "/api/v1/gallery",
        headers: {
          Authorization: `Bearer ${await getToken()}`,
        },
      });
    })(),
  );
  React.useEffect(() => {
    void (async () => {
      const client = await api.current;
      const { data } = await client.get<unknown>("filesystems");
      Parsers.isArray(data)
        .flatMap((array) =>
          Result.all(
            ...array.map((m) =>
              Parsers.isObject(m)
                .flatMap(Parsers.isNotNull)
                .flatMap((obj) => {
                  try {
                    const id = Parsers.getValueWithKey("id")(obj).flatMap(Parsers.isNumber).elseThrow();
                    const name = Parsers.getValueWithKey("name")(obj).flatMap(Parsers.isString).elseThrow();
                    const url = Parsers.getValueWithKey("url")(obj).flatMap(Parsers.isString).elseThrow();
                    return Result.Ok({
                      id,
                      name,
                      url,
                    });
                  } catch (e) {
                    return Result.Error<{
                      id: number;
                      name: string;
                      url: string;
                    }>([e instanceof Error ? e : new Error(t("unknownError"))]);
                  }
                }),
            ),
          ),
        )
        .do((newFilesystems) => setFilesystems(newFilesystems));
    })();
  }, []);
  return (
    <>
      <AddFilestoreDialog
        open={open}
        onClose={(success) => {
          setOpen(false);
          onMenuClose(success);
        }}
      />
      {FetchingData.getSuccessValue(filestoresEnabled)
        .flatMap(Parsers.isBoolean)
        .flatMap(Parsers.isTrue)
        .map(() => (
          <AccentMenuItem
            key={null}
            title={t("sidebar.addFilestore")}
            subheader={(filesystems ?? []).length === 0 ? t("sidebar.noFilestoresConfigured") : null}
            avatar={<DnsIcon />}
            onClick={() => {
              setOpen(true);
            }}
            autoFocus={autoFocus}
            tabIndex={tabIndex}
            aria-haspopup="dialog"
            compact
            disabled={(filesystems ?? []).length === 0}
          />
        ))
        .orElse(null)}
    </>
  );
};
type SidebarArgs = {
  selectedSection: GallerySection | null;
  setSelectedSection: (section: GallerySection) => void;
  drawerOpen: boolean;
  setDrawerOpen: (open: boolean) => void;
  folderId: FetchingData.Fetched<Id>;
  path: ReadonlyArray<GalleryFile> | null;
  refreshListing: () => Promise<void>;
  id: string;
  /** Shows this section's tab alone and no Create menu, as in a picker limited to one section. */
  onlySection?: GallerySection;
};
const Sidebar = ({
  selectedSection,
  setSelectedSection,
  drawerOpen,
  setDrawerOpen,
  folderId,
  path,
  refreshListing,
  id,
  onlySection,
}: SidebarArgs): React.ReactNode => {
  const sidebarRef = useLandmark("Navigation");
  const [newMenuAnchorEl, setNewMenuAnchorEl] = React.useState<HTMLElement | null>(null);
  const [dmpImportTarget, setDmpImportTarget] = React.useState<DmpImportTarget | null>(null);
  const viewport = useViewportDimensions();
  const filestoresEnabled = useDeploymentProperty("netfilestores.enabled");
  const { t } = useTranslation(["gallery", "common"]);
  React.useEffect(() => {
    autorun(() => {
      if (viewport.isViewportSmall) setDrawerOpen(false);
    });
  }, [viewport]);
  const showFilestores = FetchingData.getSuccessValue(filestoresEnabled)
    .flatMap(Parsers.isBoolean)
    .flatMap(Parsers.isTrue)
    .orElse(false);
  const { getTabIndex, getRef, eventHandlers } = useOneDimensionalRovingTabIndex<HTMLDivElement>({
    max: onlySection ? 0 : showFilestores ? 9 : 8,
  });
  return (
    <Drawer
      open={drawerOpen}
      anchor="left"
      variant={viewport.isViewportSmall ? "temporary" : "permanent"}
      onClose={() => {
        if (viewport.isViewportSmall) setDrawerOpen(false);
      }}
      role="region"
      aria-label={t("sidebar.sectionsDrawerLabel")}
      id={id}
      ref={sidebarRef as React.Ref<HTMLDivElement>}
      sx={{
        width: drawerOpen ? "200px" : "64px",
        zIndex: 1300,
        [`& .${paperClasses.root}`]: {
          position: "relative",
        },
      }}
    >
      {!onlySection && (
        <>
          <Box
            sx={{
              width: "100%",
              p: 1.5,
            }}
          >
            <Button
              onClick={(e) => setNewMenuAnchorEl(e.currentTarget)}
              fullWidth
              aria-haspopup="menu"
              variant="contained"
              color="callToAction"
              startIcon={
                <AddIcon
                  sx={{
                    marginLeft: drawerOpen ? "0px" : "11px",
                  }}
                />
              }
              sx={{ minWidth: "unset", overflowX: "hidden", height: "32px" }}
            >
              {drawerOpen && <div>{t("common:actions.create")}</div>}
            </Button>
            <SidebarCreateMenu
              anchorEl={newMenuAnchorEl}
              onClose={() => {
                if (viewport.isViewportSmall) setDrawerOpen(false);
                setNewMenuAnchorEl(null);
              }}
            >
              <UploadMenuItem
                key={"upload"}
                folderId={
                  // in the Filestores section, never fall back to folderId, which may still be a Gallery folder
                  selectedSection === "NetworkFiles"
                    ? Result.Error([new Error("Filestores have no Gallery folder")])
                    : FetchingData.getSuccessValue(folderId)
                }
                path={path}
                onUploadComplete={() => {
                  void refreshListing();
                  setNewMenuAnchorEl(null);
                  if (viewport.isViewportSmall) setDrawerOpen(false);
                }}
                onCancel={() => {
                  setNewMenuAnchorEl(null);
                  if (viewport.isViewportSmall) setDrawerOpen(false);
                }}
              />
              <NewFolderMenuItem
                key={"newFolder"}
                folderId={FetchingData.getSuccessValue(folderId)}
                path={path}
                onDialogClose={(success) => {
                  if (success) void refreshListing();
                  setNewMenuAnchorEl(null);
                  if (viewport.isViewportSmall) setDrawerOpen(false);
                }}
              />
              <AddFilestoreMenuItem
                onMenuClose={(success) => {
                  if (success) void refreshListing();
                  setNewMenuAnchorEl(null);
                  if (viewport.isViewportSmall) setDrawerOpen(false);
                }}
              />
              {/* Keep other menu items visible while DMP translations load. */}
              <Suspense fallback={null}>
                <DmpImportMenuSection
                  onSelect={(target) => {
                    setDmpImportTarget(target);
                  }}
                />
              </Suspense>
            </SidebarCreateMenu>
            {/* Render dialogs outside the menu so closing the menu does not unmount them. */}
            <DmpImportDialogs
              target={dmpImportTarget}
              onClose={() => {
                setDmpImportTarget(null);
                setNewMenuAnchorEl(null);
                if (viewport.isViewportSmall) setDrawerOpen(false);
              }}
              onImport={() => {
                if (selectedSection === "DMPs") {
                  void refreshListing();
                } else {
                  setSelectedSection("DMPs");
                }
              }}
            />
          </Box>
          <Divider />
        </>
      )}
      <Box
        {...eventHandlers}
        sx={{
          overflowY: "auto",
          overflowX: "hidden",
          position: "relative",
        }}
      >
        {/** biome-ignore lint/a11y/useSemanticElements: initial biome migration */}
        <div role="navigation">
          {onlySection ? (
            <List sx={{ position: "static" }}>
              <DrawerTab
                label={translateGallerySectionLabel(onlySection, t)}
                icon={gallerySectionIcon[onlySection]}
                index={0}
                tabIndex={getTabIndex(0)}
                ref={getRef(0)}
                drawerOpen={drawerOpen}
                selected
                onClick={() => {
                  setSelectedSection(onlySection);
                  if (viewport.isViewportSmall) setDrawerOpen(false);
                }}
              />
            </List>
          ) : (
            <>
              <List
                sx={{
                  position: "static",
                }}
              >
                <DrawerTab
                  label={t("sections.images")}
                  icon={gallerySectionIcon.Images}
                  index={0}
                  tabIndex={getTabIndex(0)}
                  ref={getRef(0)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Images"}
                  onClick={() => {
                    setSelectedSection("Images");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.audios")}
                  icon={gallerySectionIcon.Audios}
                  index={1}
                  tabIndex={getTabIndex(1)}
                  ref={getRef(1)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Audios"}
                  onClick={() => {
                    setSelectedSection("Audios");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.videos")}
                  icon={gallerySectionIcon.Videos}
                  index={2}
                  tabIndex={getTabIndex(2)}
                  ref={getRef(2)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Videos"}
                  onClick={() => {
                    setSelectedSection("Videos");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.documents")}
                  icon={gallerySectionIcon.Documents}
                  index={3}
                  tabIndex={getTabIndex(3)}
                  ref={getRef(3)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Documents"}
                  onClick={() => {
                    setSelectedSection("Documents");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.chemistry")}
                  icon={gallerySectionIcon.Chemistry}
                  index={4}
                  tabIndex={getTabIndex(4)}
                  ref={getRef(4)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Chemistry"}
                  onClick={() => {
                    setSelectedSection("Chemistry");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.miscellaneous")}
                  icon={gallerySectionIcon.Miscellaneous}
                  index={5}
                  tabIndex={getTabIndex(5)}
                  ref={getRef(5)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Miscellaneous"}
                  onClick={() => {
                    setSelectedSection("Miscellaneous");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.snippets")}
                  icon={gallerySectionIcon.Snippets}
                  index={6}
                  tabIndex={getTabIndex(6)}
                  ref={getRef(6)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "Snippets"}
                  onClick={() => {
                    setSelectedSection("Snippets");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
              </List>
              <Divider />
              <List
                sx={{
                  position: "static",
                }}
              >
                {showFilestores && (
                  <DrawerTab
                    key={null}
                    label={t("sections.networkFiles")}
                    icon={gallerySectionIcon.NetworkFiles}
                    index={7}
                    tabIndex={getTabIndex(7)}
                    ref={getRef(7)}
                    drawerOpen={drawerOpen}
                    selected={selectedSection === "NetworkFiles"}
                    onClick={() => {
                      setSelectedSection("NetworkFiles");
                      if (viewport.isViewportSmall) setDrawerOpen(false);
                    }}
                  />
                )}
                <DrawerTab
                  label={t("sections.dmps")}
                  icon={gallerySectionIcon.DMPs}
                  index={showFilestores ? 8 : 7}
                  tabIndex={getTabIndex(showFilestores ? 8 : 7)}
                  ref={getRef(showFilestores ? 8 : 7)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "DMPs"}
                  onClick={() => {
                    setSelectedSection("DMPs");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
                <DrawerTab
                  label={t("sections.pdfDocuments")}
                  icon={gallerySectionIcon.PdfDocuments}
                  index={showFilestores ? 9 : 8}
                  tabIndex={getTabIndex(showFilestores ? 9 : 8)}
                  ref={getRef(showFilestores ? 9 : 8)}
                  drawerOpen={drawerOpen}
                  selected={selectedSection === "PdfDocuments"}
                  onClick={() => {
                    setSelectedSection("PdfDocuments");
                    if (viewport.isViewportSmall) setDrawerOpen(false);
                  }}
                />
              </List>
            </>
          )}
        </div>
      </Box>
    </Drawer>
  );
};

/**
 * The gallery's main sidebar for navigating between the different sections,
 * for creating new folders, uploading new files, and connecting to external
 * filestores.
 */
export default observer(Sidebar);
