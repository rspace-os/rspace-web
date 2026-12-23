import {
  DndContext,
  type DraggableAttributes,
  DragOverlay,
  KeyboardSensor,
  MouseSensor,
  TouchSensor,
  useDndContext,
  useDraggable,
  useDroppable,
  useSensor,
  useSensors,
} from "@dnd-kit/core";
import TreeIcon from "@mui/icons-material/AccountTree";
import ArrowDownwardIcon from "@mui/icons-material/ArrowDownward";
import ArrowUpwardIcon from "@mui/icons-material/ArrowUpward";
import BrokenImageIcon from "@mui/icons-material/BrokenImage";
import CloseIcon from "@mui/icons-material/Close";
import HistoryIcon from "@mui/icons-material/History";
import HorizontalRuleIcon from "@mui/icons-material/HorizontalRule";
import LinkIcon from "@mui/icons-material/Link";
import SearchIcon from "@mui/icons-material/Search";
import SwapVertIcon from "@mui/icons-material/SwapVert";
import ViewCarouselIcon from "@mui/icons-material/ViewCarousel";
import GridIcon from "@mui/icons-material/ViewCompact";
import Avatar from "@mui/material/Avatar";
import Badge, { badgeClasses } from "@mui/material/Badge";
import Box from "@mui/material/Box";
import Breadcrumbs, { breadcrumbsClasses } from "@mui/material/Breadcrumbs";
import Button from "@mui/material/Button";
import Card from "@mui/material/Card";
import CardActionArea from "@mui/material/CardActionArea";
import Chip, { chipClasses } from "@mui/material/Chip";
import DialogContent from "@mui/material/DialogContent";
import Divider from "@mui/material/Divider";
import Fab from "@mui/material/Fab";
import Fade from "@mui/material/Fade";
import Grid from "@mui/material/Grid";
import IconButton from "@mui/material/IconButton";
import InputAdornment from "@mui/material/InputAdornment";
import Menu from "@mui/material/Menu";
import Paper, { paperClasses } from "@mui/material/Paper";
import Stack from "@mui/material/Stack";
import { alpha, lighten, type SxProps, type Theme, useTheme } from "@mui/material/styles";
import TextField from "@mui/material/TextField";
import Typography from "@mui/material/Typography";
import useMediaQuery from "@mui/material/useMediaQuery";
import { chunk } from "es-toolkit";
import { observer } from "mobx-react-lite";
import React from "react";
import { useTranslation } from "react-i18next";
import { Link as ReactRouterLink } from "react-router";
import { ACCENT_COLOR } from "../../../assets/branding/rspace/gallery";
import AccentMenuItem from "../../../components/AccentMenuItem";
import IconButtonWithTooltip from "../../../components/IconButtonWithTooltip";
import { useLandmark } from "../../../components/LandmarksContext";
import useUiPreference, { PREFERENCES } from "../../../hooks/api/useUiPreference";
import useViewportDimensions from "../../../hooks/browser/useViewportDimensions";
import { useFileImportDropZone } from "../../../hooks/ui/useFileImportDragAndDrop";
import useOneDimensionalRovingTabIndex from "../../../hooks/ui/useOneDimensionalRovingTabIndex";
import { mergeSx } from "../../../modules/common/utils/styles";
import AlertContext, { mkAlert } from "../../../stores/contexts/Alert";
import AnalyticsContext from "../../../stores/contexts/Analytics";
import * as FetchingData from "../../../util/fetchingData";
import { getByKey, Optional } from "../../../util/optional";
import RsSet from "../../../util/set";
import { match } from "../../../util/Util";
import {
  GALLERY_SECTION,
  type GallerySection,
  gallerySectionIcon,
  SELECTED_OR_FOCUS_BLUE,
  SELECTED_OR_FOCUS_BORDER,
  translateGallerySectionLabel,
} from "../common";
import { DROP_TARGET_HINT_BORDER, PULSING_DROP_TARGET_HINT } from "../dropTargetHint";
import usePrimaryAction from "../primaryActionHooks";
import {
  type Destination,
  folderDestination,
  rootDestination,
  useAlertPreviewFailed,
  useGalleryActions,
} from "../useGalleryActions";
import { type GalleryFile, type Id, idToString } from "../useGalleryListing";
import { useGallerySelection } from "../useGallerySelection";
import ActionsMenu from "./ActionsMenu";
import { useAsposePreview } from "./CallableAsposePreview";
import { useImagePreview } from "./CallableImagePreview";
import { usePdfPreview } from "./CallablePdfPreview";
import { useSnapGenePreview } from "./CallableSnapGenePreview";
import { useSnippetPreview } from "./CallableSnippetPreview";
import Carousel from "./Carousel";
import { InfoPanelForLargeViewports, InfoPanelForSmallViewports } from "./InfoPanel";
import LoadMoreButton from "./LoadMoreButton";
import { useFolderOpen } from "./OpenFolderProvider";
import PlaceholderLabel from "./PlaceholderLabel";
import TreeView from "./TreeView";

function useIsBeingMoved(): (file: GalleryFile, fileBeingMoved: GalleryFile | null | typeof undefined) => boolean {
  const selection = useGallerySelection();
  return (file, fileBeingMoved) => {
    if (fileBeingMoved === null || typeof fileBeingMoved === "undefined") return false;
    if (selection.includes(fileBeingMoved) && selection.includes(file)) return true;
    if (file.id === fileBeingMoved.id) return true;
    return false;
  };
}
/*
 * dnd-kit's public context gives a new value on every pointer or keyboard move
 * during a drag, re-rendering every component that calls useDndContext(). The
 * file cards only need the file being dragged, so DragActiveFileProvider reads
 * the context once and the cards read the dragged file from here instead.
 */
const DragActiveFileContext = React.createContext<GalleryFile | null>(null);
function DragActiveFileProvider({ children }: { children: React.ReactNode }): React.ReactNode {
  const { active } = useDndContext();
  const fileBeingMoved = (active?.data.current?.fileBeingMoved as GalleryFile | undefined) ?? null;
  return <DragActiveFileContext.Provider value={fileBeingMoved}>{children}</DragActiveFileContext.Provider>;
}
const DragOverlayContents = observer(() => {
  const dndContext = useDndContext();
  const selection = useGallerySelection();
  let numberBeingMoved = 0;
  if (dndContext.active) {
    if (selection.includes(dndContext.active?.data.current?.fileBeingMoved as GalleryFile))
      numberBeingMoved = selection.size;
    else numberBeingMoved = 1;
  }
  return (
    <Badge
      badgeContent={numberBeingMoved}
      color="callToAction"
      sx={(theme) => ({
        width: "100%",
        height: "100%",
        borderRadius: "5px",
        backgroundColor: alpha(theme.palette.callToAction.background, 0.15),
        border: `2px solid ${theme.palette.callToAction.main}`,
        cursor: "grabbing",
        [`& .${badgeClasses.badge}`]: {
          height: "75px",
          width: "75px",
          right: "50%",
          top: "50%",
          fontSize: "2em",
          borderRadius: "50%",
        },
      })}
    ></Badge>
  );
});
const DragCancelFab = () => {
  const { t } = useTranslation("gallery");
  const dndContext = useDndContext();
  const dndInProgress = Boolean(dndContext.active);
  const { setNodeRef: setDropRef, isOver } = useDroppable({
    id: "cancel",
    disabled: false,
    // @ts-expect-error possibly we don't need to pass this, but it seems to work just fine
    data: null,
  });
  const dropStyle = isOver ? { border: SELECTED_OR_FOCUS_BORDER } : PULSING_DROP_TARGET_HINT;
  return (
    <>
      {dndInProgress && (
        <Box
          sx={{
            position: "fixed",
            right: "16px",
            bottom: "16px",
          }}
        >
          <Fab
            variant="extended"
            color="primary"
            ref={(node) => {
              setDropRef(node);
            }}
            sx={dropStyle}
          >
            {t("mainPanel.cancelDrag")}
          </Fab>
        </Box>
      )}
    </>
  );
};
const BreadcrumbLink = React.forwardRef<
  HTMLDivElement,
  {
    /*
     * Undefined means that it is a link to the root of the section
     */
    folder?: GalleryFile;
    section: GallerySection;
    setSelectedSection: (section: GallerySection) => void;
    tabIndex: number;
    sx?: SxProps<Theme>;
  }
>(({ folder, section, setSelectedSection, tabIndex, sx }, ref) => {
  const { setNodeRef: setDropRef, isOver } = useDroppable({
    id: `/${[section, ...(folder?.path.map(({ name }) => name) ?? []), folder?.name ?? ""].join("/")}/`,
    disabled: false,
    data: {
      path: folder?.path ?? [],
      destination: folder ? folderDestination(folder) : rootDestination(),
    },
  });
  const { openFolder } = useFolderOpen();
  const { trackEvent } = React.useContext(AnalyticsContext);
  const { t } = useTranslation("gallery");
  const icon = folder ? undefined : getByKey(section, gallerySectionIcon).orElse(undefined);
  const label = folder?.name ?? translateGallerySectionLabel(section, t);
  return (
    <Box
      ref={(node: HTMLDivElement | null) => {
        setDropRef(node);
        if (!ref) return;
        if (typeof ref === "function") ref(node);
        else ref.current = node;
      }}
      onClick={(e: React.MouseEvent<HTMLDivElement, MouseEvent>) => {
        e.preventDefault();
        e.stopPropagation();
        trackEvent("user:tap:breadcrumb:gallery");
        if (folder) {
          openFolder(folder);
        } else {
          setSelectedSection(section);
        }
      }}
      tabIndex={tabIndex}
      sx={mergeSx(isOver ? { border: SELECTED_OR_FOCUS_BORDER } : undefined, sx)}
    >
      <Chip
        clickable
        component={ReactRouterLink}
        to=""
        // The Box onClick handles navigation; block the Link's own `to=""` nav, which would drop
        // the ?mediaType search param and reset the section to Images.
        onClick={(e: React.MouseEvent) => {
          e.preventDefault();
        }}
        label={label}
        icon={React.isValidElement(icon) ? icon : undefined}
        sx={(theme) => ({
          height: theme.spacing(3.5),
          color: alpha(theme.palette.primary.contrastText, 0.85),
          paddingLeft: theme.spacing(0.5),
          paddingRight: theme.spacing(0.5),
          paddingTop: theme.spacing(0.25),
          paddingBottom: theme.spacing(0.25),
          border: `2px solid ${theme.palette.primary.main}`,
          fontWeight: 500,
          fontSize: "1rem",
          cursor: "pointer",
          [`& .${chipClasses.icon}`]: {
            fontSize: "1.05rem",
            marginRight: theme.spacing(-0.5),
          },
        })}
      />
    </Box>
  );
});
BreadcrumbLink.displayName = "BreadcrumbLink";
const Path = observer(
  ({
    section,
    path,
    setSelectedSection,
  }: {
    section: GallerySection;
    path: ReadonlyArray<GalleryFile>;
    setSelectedSection: (newSection: GallerySection) => void;
  }) => {
    const { t } = useTranslation("gallery");
    const {
      eventHandlers: { onFocus, onBlur, onKeyDown },
      getTabIndex,
      getRef,
    } = useOneDimensionalRovingTabIndex<HTMLDivElement>({
      max: path.length,
      direction: "row",
    });
    const selection = useGallerySelection();
    const { addAlert } = React.useContext(AlertContext);
    return (
      <Stack direction="row">
        <Breadcrumbs
          onFocus={onFocus}
          onBlur={onBlur}
          onKeyDown={onKeyDown}
          aria-label={t("mainPanel.breadcrumbsLabel")}
          sx={{
            [`& .${breadcrumbsClasses.ol}`]: {
              flexWrap: "nowrap",
              overflowX: "auto",
            },
            [`& .${breadcrumbsClasses.separator}`]: {
              marginLeft: (theme) => theme.spacing(0.5),
              marginRight: (theme) => theme.spacing(0.5),
            },
          }}
        >
          <BreadcrumbLink
            section={section}
            setSelectedSection={setSelectedSection}
            sx={{
              pl: 1,
            }}
            ref={getRef(0)}
            tabIndex={getTabIndex(0)}
          />
          {selection
            .asSet()
            .only.map((f) => f.path)
            .orElse(path)
            .map((f, i) => (
              <BreadcrumbLink
                key={f.key}
                folder={f}
                section={section}
                setSelectedSection={setSelectedSection}
                ref={getRef(i + 1)}
                tabIndex={getTabIndex(i + 1)}
              />
            ))}
        </Breadcrumbs>
        <IconButtonWithTooltip
          title={t("mainPanel.copyToClipboard")}
          onClick={() => {
            void (async () => {
              try {
                await navigator.clipboard.writeText(
                  `${window.location.origin}/gallery${Optional.fromNullable(
                    selection
                      .asSet()
                      .only.map((f) => f.path)
                      .orElse(path)
                      .at(-1),
                  )
                    .map(({ id }) => `/${idToString(id).elseThrow()}`)
                    .orElse(`?mediaType=${section}`)}`,
                );
                addAlert(
                  mkAlert({
                    message: t("mainPanel.linkCopied"),
                    variant: "success",
                  }),
                );
              } catch (e) {
                console.error(e);
                addAlert(
                  mkAlert({
                    message: t("mainPanel.linkCopyFailed"),
                    variant: "error",
                  }),
                );
              }
            })();
          }}
          color="standardIcon"
          icon={<LinkIcon />}
          sx={{
            backgroundColor: (theme) => alpha(lighten(theme.palette.primary.main, 0.1), 0.6),
            "&:hover": {
              backgroundColor: (theme) => alpha(lighten(theme.palette.primary.main, 0.1), 0.85),
            },
            padding: "2px",
            marginLeft: (theme) => theme.spacing(1),
          }}
        />
      </Stack>
    );
  },
);
const StyledMenu = (props: React.ComponentProps<typeof Menu>) => (
  <Menu
    {...props}
    sx={{
      [`& .${paperClasses.root}`]: {
        ...(props.anchorEl
          ? {
              transform: "translate(0px, 4px) !important",
            }
          : {}),
      },
      ...props.sx,
    }}
  />
);
/*
 * The one place a card reads whether its file is selected. It runs inside an
 * observer, and the selection's observable map tracks `has` per key, so only
 * the cards whose membership changed re-render on a selection change.
 */
function useIsFileSelected(file: GalleryFile): boolean {
  return useGallerySelection().includes(file);
}

type FileCardBodyProps = {
  file: GalleryFile;
  selected: boolean;
  isOver: boolean;
  isDropCandidate: boolean;
  inDraggedGroup: boolean;
  uploadOver: boolean;
  tabIndex: number;
  transitionDelayMs: number;
  prefersMoreContrast: boolean;
  prefersReducedMotion: boolean;
  nodeRef: (node: HTMLDivElement | null) => void;
  attributes: Omit<DraggableAttributes, "role">;
  onMouseDown: (event: React.MouseEvent<HTMLDivElement>) => void;
  onMouseUp: () => void;
  onTouchStart: (event: React.TouchEvent<HTMLDivElement>) => void;
  onTouchEnd: () => void;
  onTouchCancel: () => void;
  onKeyDown: (event: React.KeyboardEvent<HTMLDivElement>) => void;
  onDragEnter: (event: React.DragEvent) => void;
  onDragOver: (event: React.DragEvent) => void;
  onDragLeave: (event: React.DragEvent) => void;
  onDrop: (event: React.DragEvent) => void;
  onCardClick: (event: React.MouseEvent, file: GalleryFile) => void;
  onCardFocus: () => void;
  onCardBlur: () => void;
};

/*
 * FileCardShell re-renders whenever dnd-kit's internal context changes (on
 * every change of drag state or drop target, for every card), so it only
 * derives primitives and keeps every callback stable. FileCardBody holds the
 * MUI tree and re-renders only when what it shows changes. It is an observer,
 * not a bare React.memo, because it reads MobX-backed file properties such as
 * the name, so a renamed file still updates.
 */
const FileCardBody = observer(function FileCardBody({
  file,
  selected,
  isOver,
  isDropCandidate,
  inDraggedGroup,
  uploadOver,
  tabIndex,
  transitionDelayMs,
  prefersMoreContrast,
  prefersReducedMotion,
  nodeRef,
  attributes,
  onMouseDown,
  onMouseUp,
  onTouchStart,
  onTouchEnd,
  onTouchCancel,
  onKeyDown,
  onDragEnter,
  onDragOver,
  onDragLeave,
  onDrop,
  onCardClick,
  onCardFocus,
  onCardBlur,
}: FileCardBodyProps) {
  const { t } = useTranslation("gallery");
  const NAME_STYLES = {
    LINE_HEIGHT: 1.5,
    FONT_SIZE: "0.8125rem",
  };
  const dropStyle = isOver
    ? { borderColor: SELECTED_OR_FOCUS_BLUE }
    : isDropCandidate
      ? { border: DROP_TARGET_HINT_BORDER, borderRadius: "8px" }
      : {};
  return (
    <Fade in={true} timeout={prefersReducedMotion ? 0 : 400}>
      <Card
        component="div"
        elevation={0}
        sx={(theme) => ({
          height: "150px",
          ...(selected
            ? {
                border: prefersMoreContrast ? "2px solid black" : SELECTED_OR_FOCUS_BORDER,
                "&:hover": {
                  border: prefersMoreContrast ? "2px solid black !important" : `${SELECTED_OR_FOCUS_BORDER} !important`,
                  backgroundColor: `${alpha(theme.palette.callToAction.background, 0.05)} !important`,
                },
                backgroundColor: alpha(theme.palette.callToAction.background, 0.15),
              }
            : {}),
          borderRadius: "8px",
          boxShadow: selected ? "none" : `hsl(${ACCENT_COLOR.main.hue} 66% 20% / 20%) 0px 2px 8px 0px`,
          ...dropStyle,
          ...(inDraggedGroup ? { opacity: 0.2 } : {}),
          ...(uploadOver ? { borderColor: SELECTED_OR_FOCUS_BLUE } : {}),
          /*
           * We don't need the outline as the selected styles will indicate
           * which item has focus
           */
          outline: "none",
          /*
           * This way, the animation takes the same amount of time (36ms) for
           * each row of cards
           */
          transitionDelay: prefersReducedMotion ? "0s" : `${transitionDelayMs}ms !important`,
        })}
        /*
         * These are for dragging files from outside the browser
         */
        onDrop={onDrop}
        onDragOver={onDragOver}
        onDragEnter={onDragEnter}
        onDragLeave={onDragLeave}
        /*
         * These are for dragging files between folders within the gallery
         */
        ref={nodeRef}
        onMouseDown={onMouseDown}
        onMouseUp={onMouseUp}
        onTouchStart={onTouchStart}
        onTouchEnd={onTouchEnd}
        onTouchCancel={onTouchCancel}
        onKeyDown={onKeyDown}
        {...attributes}
        tabIndex={tabIndex}
        onFocus={onCardFocus}
        onBlur={onCardBlur}
      >
        <CardActionArea
          role="gridcell"
          aria-selected={selected}
          tabIndex={-1}
          onFocus={(e) => {
            /*
             * We're manually handling focus states through a roving tab
             * index on the GridView component, so we don't need to
             * handle focus state triggered by keyboard events here.
             * Moreover, we don't want mouse events, such as clicking, to
             * trigger a focus event either as the file with the current
             * tab stop will end up selected instead of the one the
             * user taps.
             */
            e.stopPropagation();
          }}
          onClick={(e) => {
            onCardClick(e, file);
          }}
          sx={{
            height: "100%",
          }}
        >
          <Grid
            container
            sx={{
              height: "100%",
              flexWrap: "nowrap",
              flexDirection: "column",
            }}
          >
            <Grid
              sx={{
                flexShrink: 0,
                padding: "8px",
                display: "flex",
                alignItems: "center",
                justifyContent: "center",
                height: "calc(100% - 9999999px)",
                flexDirection: "column",
                flexGrow: 1,
              }}
            >
              <Avatar
                src={file.thumbnailUrl}
                variant="rounded"
                sx={{
                  width: "auto",
                  height: "100%",
                  aspectRatio: "1 / 1",
                  fontSize: "5em",
                  backgroundColor: "transparent",
                  pointerEvents: "none",
                }}
                slotProps={{
                  img: {
                    role: "presentation",
                  },
                }}
              >
                <BrokenImageIcon fontSize="inherit" />
              </Avatar>
            </Grid>
            <Grid
              container
              direction="row"
              sx={{
                alignItems: "baseline",
                flexWrap: "nowrap",
                padding: "8px",
                paddingTop: 0,
              }}
            >
              <Grid
                sx={{
                  // give room for two lines of text
                  lineHeight: NAME_STYLES.LINE_HEIGHT,
                  fontSize: NAME_STYLES.FONT_SIZE,
                  minHeight: `calc(2* ${NAME_STYLES.LINE_HEIGHT}* ${NAME_STYLES.FONT_SIZE})`,
                  display: "flex",
                  flexDirection: "column",
                  justifyContent: "end",
                  flexGrow: 1,
                  textAlign: "center",
                }}
              >
                <Typography
                  sx={{
                    ...(selected
                      ? {
                          backgroundColor: (theme) => (prefersMoreContrast ? "black" : theme.palette.callToAction.main),
                          p: 0.25,
                          borderRadius: "4px",
                          mx: 0.5,
                          color: (theme) => (prefersMoreContrast ? "white" : theme.palette.callToAction.contrastText),
                        }
                      : {}),
                    fontSize: "0.8125rem",
                    fontWeight: prefersMoreContrast ? 700 : 400,
                    // wrap onto a second line, but use an ellipsis after that
                    overflowWrap: "anywhere",
                    overflow: "hidden",
                    textOverflow: "ellipsis",
                    display: "-webkit-box",
                    WebkitLineClamp: "2",
                    WebkitBoxOrient: "vertical",
                  }}
                >
                  {file.name}
                </Typography>
              </Grid>
            </Grid>
          </Grid>
          {/* Version 1 normally needs no badge, but a version being viewed
              historically always does, however low its number. */}
          {typeof file.version === "number" && (file.version > 1 || typeof file.pinnedVersion === "number") && (
            <Box
              aria-label={
                typeof file.pinnedVersion === "number"
                  ? t("mainPanel.historicalVersionLabel", { version: file.version })
                  : t("mainPanel.versionLabel", { version: file.version })
              }
              sx={(theme) => ({
                position: "absolute",
                top: "0",
                right: "0",
                margin: theme.spacing(0.25),
                padding: theme.spacing(0.25, 0.5),
                borderRadius: "5px",
                display: "flex",
                alignItems: "center",
                gap: theme.spacing(0.25),
                color: prefersMoreContrast
                  ? "rgb(255,255,255)"
                  : `hsl(${ACCENT_COLOR.contrastText.hue}deg, ${ACCENT_COLOR.contrastText.saturation}%, ${ACCENT_COLOR.contrastText.lightness}%, 100%)`,
                border: `1px solid hsl(${ACCENT_COLOR.background.hue}deg, ${ACCENT_COLOR.background.saturation}%, ${ACCENT_COLOR.background.lightness}%)`,
                ...(selected
                  ? {
                      borderColor: prefersMoreContrast ? "black" : theme.palette.callToAction.main,
                    }
                  : {}),
              })}
            >
              {`v${file.version}`}
              {/* The same clock as a version-pinned Inventory link. Decorative:
                  the Box's own label already says the version is an old one. */}
              {typeof file.pinnedVersion === "number" && <HistoryIcon fontSize="inherit" />}
            </Box>
          )}
        </CardActionArea>
      </Card>
    </Fade>
  );
});

const FileCardShell = observer(function FileCardShell({
  file,
  index,
  cardWidthUnits,
  isFocusTarget,
  focusFileCardRef,
  prefersMoreContrast,
  prefersReducedMotion,
  onCardClick,
  onCardFocus,
  onCardBlur,
}: {
  file: GalleryFile;
  index: number;
  cardWidthUnits: number;
  isFocusTarget: boolean;
  focusFileCardRef: React.MutableRefObject<HTMLDivElement | null>;
  prefersMoreContrast: boolean;
  prefersReducedMotion: boolean;
  onCardClick: (event: React.MouseEvent, file: GalleryFile) => void;
  onCardFocus: () => void;
  onCardBlur: () => void;
}) {
  const { uploadFiles } = useGalleryActions();
  const { openFolder } = useFolderOpen();
  const selection = useGallerySelection();
  const selected = useIsFileSelected(file);
  const isBeingMoved = useIsBeingMoved();
  const activeFileBeingMoved = React.useContext(DragActiveFileContext);
  const { trackEvent } = React.useContext(AnalyticsContext);
  const dropZone = useFileImportDropZone({
    onDrop: (files) => {
      void uploadFiles(file.id, files).then(() => {
        trackEvent("user:drag_uploads:file:into_folder");
      });
      /*
       * No need to refresh the listing as the uploaded file has been
       * placed inside a folder into which the user cannot currently see
       */
    },
    disabled: !file.isFolder,
  });

  /*
   * When file.id can be null (some external filestores), we happen to
   * not support drag-and-drop. If want to support drag-and-drop there
   * in the future then we will need to combine id and pathAsString to
   * create a unique id for every file.
   */
  const beingMoved = isBeingMoved(file, activeFileBeingMoved);
  const { setNodeRef: setDropRef, isOver } = useDroppable({
    id: file.id ?? -1,
    disabled: !file.isFolder || beingMoved || file.id === null,
    data: {
      path: file.path,
      destination: folderDestination(file),
    },
  });
  const {
    attributes,
    listeners,
    setNodeRef: setDragRef,
  } = useDraggable({
    disabled: file.id === null,
    id: file.id ?? -1,
    data: {
      fileBeingMoved: file,
    },
  });
  /*
   * DndKit wants to set the role to "button" but if we do that then the
   * keyboard controls of MUI's SimpleTreeView stop working. Keeping the
   * correct role for tree items doesn't prevent DndKit from working. The
   * attributes object is DndKit's own memoised value, so copy it rather than
   * deleting from it.
   */
  const attributesWithoutRole = React.useMemo(() => {
    const { role: _role, ...rest } = attributes;
    return rest;
  }, [attributes]);

  /*
   * The body's callbacks never change, so they read the latest of these
   * values when they run. Handlers only run after a commit, by which time
   * this layout effect has updated them.
   */
  const latest = React.useRef({ file, listeners, dropZone, openFolder });
  React.useLayoutEffect(() => {
    latest.current = { file, listeners, dropZone, openFolder };
  });

  /*
   * When the user taps the FileCard, we don't want to immediately
   * trigger useDraggable's listeners because otherwise react gets bogged
   * down in re-rendering all of the FileCards a couple of times over
   * before actually updating the new selection state. When the user taps,
   * onMouseDown/onTouchStart trigger which causes a re-rendering with
   * drag-and-drop active, then onMouseUp/onTouchEnd fire immediately
   * after triggering another re-rendering with drag-and-drop not active,
   * and then onClick fires to update the selection state.
   *
   * This ref contains a setTimeout handle that is
   * intended to only fire onMouseDown/onTouchStart if the user holds the
   * mouse key/their finger down for more than half a second to prevent
   * these excessive re-renders and make the UI more responsive in
   * updating the selection state.
   */
  const dndDebounce = React.useRef<ReturnType<typeof setTimeout> | null>(null);
  const clearDndDebounce = React.useCallback(() => {
    if (dndDebounce.current !== null) {
      clearTimeout(dndDebounce.current);
      dndDebounce.current = null;
    }
  }, []);
  const onMouseDown = React.useCallback(
    (event: React.MouseEvent<HTMLDivElement>) => {
      clearDndDebounce();
      dndDebounce.current = setTimeout(() => {
        dndDebounce.current = null;
        latest.current.listeners?.onMouseDown(event);
      }, 500);
    },
    [clearDndDebounce],
  );
  const onTouchStart = React.useCallback(
    (event: React.TouchEvent<HTMLDivElement>) => {
      clearDndDebounce();
      dndDebounce.current = setTimeout(() => {
        dndDebounce.current = null;
        latest.current.listeners?.onTouchStart(event);
      }, 500);
    },
    [clearDndDebounce],
  );
  /*
   * A card that is removed, or mounted again in another row, while held must
   * not start a drag: a new card may already have registered the same file.
   */
  React.useEffect(() => clearDndDebounce, [clearDndDebounce]);
  /*
   * A folder opens on Space. Every other file leaves the key to the
   * KeyboardSensor of the drag-and-drop mechanism, which picks it up.
   */
  const onKeyDown = React.useCallback((event: React.KeyboardEvent<HTMLDivElement>) => {
    const { file: currentFile, listeners: currentListeners, openFolder: open } = latest.current;
    if (currentFile.canOpen.isOk) {
      if (event.key === " ") open(currentFile);
      return;
    }
    currentListeners?.onKeyDown(event);
  }, []);
  const onDragEnter = React.useCallback((event: React.DragEvent) => latest.current.dropZone.onDragEnter(event), []);
  const onDragOver = React.useCallback((event: React.DragEvent) => latest.current.dropZone.onDragOver(event), []);
  const onDragLeave = React.useCallback((event: React.DragEvent) => latest.current.dropZone.onDragLeave(event), []);
  const onDrop = React.useCallback((event: React.DragEvent) => latest.current.dropZone.onDrop(event), []);

  /*
   * One ref callback for the card's whole life. A new callback on each render
   * would make React detach and re-attach it, and dnd-kit would unobserve and
   * re-observe the card in its ResizeObserver during a drag.
   */
  const cardNode = React.useRef<HTMLDivElement | null>(null);
  const nodeRef = React.useCallback(
    (node: HTMLDivElement | null) => {
      cardNode.current = node;
      setDropRef(node);
      setDragRef(node);
    },
    [setDropRef, setDragRef],
  );
  React.useLayoutEffect(() => {
    if (!isFocusTarget) return;
    const node = cardNode.current;
    focusFileCardRef.current = node;
    return () => {
      if (focusFileCardRef.current === node) focusFileCardRef.current = null;
    };
  }, [isFocusTarget, focusFileCardRef]);

  // Only the entry fade uses this, so a later change of index changes nothing.
  const [transitionDelayMs] = React.useState(() => (index + 1) * cardWidthUnits * 3);

  return (
    <FileCardBody
      file={file}
      selected={selected}
      isOver={isOver}
      isDropCandidate={activeFileBeingMoved !== null && file.isFolder && !beingMoved && !isOver}
      inDraggedGroup={
        activeFileBeingMoved !== null &&
        (selection.includes(activeFileBeingMoved) ? selected : file.id === activeFileBeingMoved.id)
      }
      uploadOver={dropZone.over}
      tabIndex={isFocusTarget ? 0 : -1}
      transitionDelayMs={transitionDelayMs}
      prefersMoreContrast={prefersMoreContrast}
      prefersReducedMotion={prefersReducedMotion}
      nodeRef={nodeRef}
      attributes={attributesWithoutRole}
      onMouseDown={onMouseDown}
      onMouseUp={clearDndDebounce}
      onTouchStart={onTouchStart}
      onTouchEnd={clearDndDebounce}
      onTouchCancel={clearDndDebounce}
      onKeyDown={onKeyDown}
      onDragEnter={onDragEnter}
      onDragOver={onDragOver}
      onDragLeave={onDragLeave}
      onDrop={onDrop}
      onCardClick={onCardClick}
      onCardFocus={onCardFocus}
      onCardBlur={onCardBlur}
    />
  );
});
const CARD_WIDTH = {
  xs: 6,
  sm: 4,
  md: 4,
  lg: 3,
  xl: 2,
};
const GridView = observer(
  ({
    listing,
  }: {
    listing:
      | {
          tag: "empty";
          reason: string;
          refreshing: boolean;
        }
      | {
          tag: "list";
          list: ReadonlyArray<GalleryFile>;
          totalHits: number;
          loadMore: Optional<() => Promise<void>>;
          refreshing: boolean;
        };
  }) => {
    const theme = useTheme();
    const { t } = useTranslation("gallery");
    const dndInProgress = React.useContext(DragActiveFileContext) !== null;
    const selection = useGallerySelection();
    const { openImagePreview } = useImagePreview();
    const { openPdfPreview } = usePdfPreview();
    const alertPreviewFailed = useAlertPreviewFailed();
    const { openAsposePreview } = useAsposePreview();
    const { openSnapGenePreview } = useSnapGenePreview();
    const { openFolder } = useFolderOpen();
    const { openSnippetPreview } = useSnippetPreview();
    const primaryAction = usePrimaryAction();
    const viewportDimensions = useViewportDimensions();
    const prefersMoreContrast = useMediaQuery("(prefers-contrast: more)", { noSsr: true });
    const prefersReducedMotion = useMediaQuery("(prefers-reduced-motion: reduce)", { noSsr: true });
    const cardWidthUnits = CARD_WIDTH[viewportDimensions.viewportSize];
    const cols = 12 / cardWidthUnits;
    const list = listing.tag === "list" ? listing.list : [];

    /*
     * The key of the file that is the roving tab stop. When the user tabs to
     * the grid, initially the first card has focus. They can then use the
     * arrow keys, as implemented below, to move that focus. If they then tab
     * away from the grid and back again, the last card they had focussed is
     * remembered and returned to. It is a key, not a position, so that it
     * stays on the same file when files are inserted before it. When that
     * file leaves the listing (moved or deleted), the tab stop stays at the
     * same position, clamped to the listing, and adopts the file now there.
     */
    const [tabStopKey, setTabStopKey] = React.useState<GalleryFile["key"] | null>(null);
    const lastTabStopIndex = React.useRef(0);
    const indexOfTabStopKey = list.findIndex((f) => f.key === tabStopKey);
    const tabStopIndex =
      indexOfTabStopKey === -1 ? Math.min(lastTabStopIndex.current, Math.max(list.length - 1, 0)) : indexOfTabStopKey;
    const tabIndexCoord = { x: tabStopIndex % cols, y: Math.floor(tabStopIndex / cols) };
    const fileAtTabStop: GalleryFile | undefined = list[tabStopIndex];
    React.useLayoutEffect(() => {
      lastTabStopIndex.current = tabStopIndex;
    });
    React.useEffect(() => {
      if (tabStopKey !== null && indexOfTabStopKey === -1 && fileAtTabStop) setTabStopKey(fileAtTabStop.key);
    }, [tabStopKey, indexOfTabStopKey, fileAtTabStop]);

    /*
     * the card that has focus, if the grid has focus, otherwise the card that
     * would have focus if the grid had focus. The card that is the tab stop
     * puts its node here.
     */
    const focusFileCardRef = React.useRef<HTMLDivElement | null>(null);
    const gridRef = React.useRef<HTMLDivElement | null>(null);

    /*
     * Whether focus is on a card, or was on one that has since been removed
     * (the browser then leaves focus on the body, and may not send a blur).
     * Focus elsewhere on the page is never pulled back into the grid.
     */
    const [gridHasFocus, setGridHasFocus] = React.useState(false);
    const focusIsInOrLostFromGrid = (): boolean => {
      if (!gridHasFocus) return false;
      const active = document.activeElement;
      if (active === null || active === document.body) return true;
      return gridRef.current?.contains(active) ?? false;
    };

    /*
     * When the tab stop changes, perhaps because an arrow key has been
     * tapped, we want to set focus to the card that should have focus.
     */
    React.useEffect(() => {
      if (focusIsInOrLostFromGrid()) focusFileCardRef.current?.focus();
    }, [tabStopKey]);

    /*
     * A card that moves to another row when the listing changes is mounted
     * again, and the browser drops focus from the old node. Put it back on
     * the same file.
     */
    React.useLayoutEffect(() => {
      if (!gridHasFocus) return;
      if (document.activeElement !== null && document.activeElement !== document.body) return;
      focusFileCardRef.current?.focus();
    }, [list]);

    /*
     * This variable stores the Id of the last file that was focussed -- either
     * by tapping or by moving the focus with the arrow keys -- without shift
     * being held down. It forms the corner point of a selected region of
     * files; the opposite corner being defined by the file that is focussed
     * whilst shift is held.
     *
     * We use an Id, rather than a reference to the GalleryFile or the
     * coordinates in the grid, because if the listing is refreshed after an
     * action has been performed, the selection is maintained because it too is
     * based on Ids (see ../useGallerySelection) and thus expanding the
     * selection with shift should continue from that existing selection.
     *
     * It is null when this component is initially mounted but as soon as the
     * user has focussed any file (without shift being held) it holds the Id of
     * that last focussed file. Even if the selection is cleared with the
     * escape key or the only selected files deleted, this variable maintains
     * that Id.
     */
    const [shiftOriginFileId, setShiftOriginFileId] = React.useState<null | Id>(null);

    /*
     * The card callbacks below never change, so that a card whose own state
     * has not changed does not re-render. They read the current values from
     * here when they run, which is always after a commit.
     */
    const latest = React.useRef({
      list,
      cols,
      shiftOriginFileId,
      selection,
      primaryAction,
      openFolder,
      openImagePreview,
      openPdfPreview,
      openAsposePreview,
      openSnapGenePreview,
      openSnippetPreview,
      alertPreviewFailed,
    });
    React.useLayoutEffect(() => {
      latest.current = {
        list,
        cols,
        shiftOriginFileId,
        selection,
        primaryAction,
        openFolder,
        openImagePreview,
        openPdfPreview,
        openAsposePreview,
        openSnapGenePreview,
        openSnippetPreview,
        alertPreviewFailed,
      };
    });

    const onCardFocus = React.useCallback(() => {
      setGridHasFocus(true);
    }, []);
    const onCardBlur = React.useCallback(() => {
      setGridHasFocus(false);
    }, []);
    const onCardClick = React.useCallback((e: React.MouseEvent, file: GalleryFile) => {
      const {
        list: currentList,
        cols: currentCols,
        shiftOriginFileId: currentShiftOriginFileId,
        selection: currentSelection,
      } = latest.current;
      const index = currentList.findIndex((f) => f.key === file.key);
      if (index === -1) return;
      const x = index % currentCols;
      const y = Math.floor(index / currentCols);
      if (e.shiftKey) {
        if (currentShiftOriginFileId === null) return;
        const indexOfShiftOriginFile = currentList.findIndex((f) => f.id === currentShiftOriginFileId);
        /*
         * if shiftOriginFileId is an Id of a file that has been
         * deleted then it will no longer be in the listing, will not
         * be visible and this code should act as if no file has been
         * focussed
         */
        if (indexOfShiftOriginFile === -1) return;
        const shiftOriginX = indexOfShiftOriginFile % currentCols;
        const shiftOriginY = Math.floor(indexOfShiftOriginFile / currentCols);
        const toSelect = currentList.filter((_file, i) => {
          const coord = {
            x: i % currentCols,
            y: Math.floor(i / currentCols),
          };
          return (
            coord.x >= Math.min(x, shiftOriginX) &&
            coord.x <= Math.max(x, shiftOriginX) &&
            coord.y >= Math.min(y, shiftOriginY) &&
            coord.y <= Math.max(y, shiftOriginY)
          );
        });
        currentSelection.clear();
        toSelect.forEach((f) => {
          currentSelection.append(f);
        });
        setTabStopKey(file.key);
      } else if (e.ctrlKey || e.metaKey) {
        if (currentSelection.includes(file)) {
          currentSelection.remove(file);
        } else {
          currentSelection.append(file);
        }
        setTabStopKey(file.key);
      } else {
        // on double click, try and figure out what the user would want
        // to do with a file of this type based on what services are
        // configured
        if (e.detail > 1) {
          const {
            primaryAction: currentPrimaryAction,
            openFolder: currentOpenFolder,
            openImagePreview: currentOpenImagePreview,
            openPdfPreview: currentOpenPdfPreview,
            openAsposePreview: currentOpenAsposePreview,
            openSnapGenePreview: currentOpenSnapGenePreview,
            openSnippetPreview: currentOpenSnippetPreview,
            alertPreviewFailed: currentAlertPreviewFailed,
          } = latest.current;
          currentPrimaryAction(file).do((action) => {
            if (action.tag === "open") {
              currentOpenFolder(file);
              return;
            }
            if (action.tag === "image") {
              void action
                .downloadHref()
                .then((downloadHref) => {
                  currentOpenImagePreview(downloadHref, {
                    caption: action.caption,
                  });
                })
                .catch(currentAlertPreviewFailed);
              return;
            }
            if (action.tag === "collabora") {
              window.open(action.url);
              return;
            }
            if (action.tag === "officeonline") {
              window.open(action.url);
              return;
            }
            if (action.tag === "pdf") {
              void action
                .downloadHref()
                .then((downloadHref) => {
                  currentOpenPdfPreview(downloadHref);
                })
                .catch(currentAlertPreviewFailed);
              return;
            }
            if (action.tag === "aspose") {
              void currentOpenAsposePreview(file);
            }
            if (action.tag === "snapgene") {
              void currentOpenSnapGenePreview(file);
            }
            if (action.tag === "snippet") {
              void currentOpenSnippetPreview(file);
            }
          });
          return;
        }
        currentSelection.clear();
        currentSelection.append(file);
        setShiftOriginFileId(file.id);
        setTabStopKey(file.key);
      }
    }, []);

    if (listing.tag === "empty")
      return (
        <div key={listing.reason}>
          <Fade in={true} timeout={prefersReducedMotion ? 0 : 300}>
            <div>
              <PlaceholderLabel>
                {listing.refreshing ? t("mainPanel.refreshing") : (listing.reason ?? t("mainPanel.noFolders"))}
              </PlaceholderLabel>
            </div>
          </Fade>
        </div>
      );
    return (
      <>
        <Box
          ref={gridRef}
          role="grid"
          aria-label={t("mainPanel.gridViewLabel")}
          aria-multiselectable="true"
          sx={{
            display: "grid",
            gridTemplateColumns: `repeat(${cols}, 1fr)`,
            gap: theme.spacing(2),
            width: "100%",
          }}
          onKeyDown={(e) => {
            if (dndInProgress) return;
            if (e.key === "Escape") {
              selection.clear();
              return;
            }
            const newCoord: {
              [key: string]: ({ x, y }: { x: number; y: number }) => {
                x: number;
                y: number;
              };
            } = {
              ArrowRight: ({ x, y }) => ({
                x: Math.min(x + 1, cols - 1),
                y,
              }),
              ArrowLeft: ({ x, y }) => ({
                x: Math.max(x - 1, 0),
                y,
              }),
              ArrowDown: ({ x, y }) => ({
                x,
                y: Math.min(y + 1, Math.floor(listing.list.length / cols)),
              }),
              ArrowUp: ({ x, y }) => ({
                x,
                y: Math.max(y - 1, 0),
              }),
            };
            if (!(e.key in newCoord)) return;
            e.preventDefault();
            const { x, y } = newCoord[e.key](tabIndexCoord);

            /*
             * This check prevents the user from moving passed the end of the
             * last row if it doesn't fill a complete row or down in a column
             * that doesn't have `listing.list.length / cols` rows
             */
            if (y * cols + (x + 1) > listing.list.length) return;
            let origin = {
              x,
              y,
            };
            if (e.shiftKey) {
              if (shiftOriginFileId !== null) {
                const indexOfShiftOriginFile = listing.list.findIndex((f) => f.id === shiftOriginFileId);
                const shiftOriginX = indexOfShiftOriginFile % cols;
                const shiftOriginY = Math.floor(indexOfShiftOriginFile / cols);
                origin = {
                  x: shiftOriginX,
                  y: shiftOriginY,
                };
              } else {
                origin = tabIndexCoord;
              }
            }
            const left = Math.min(x, origin.x);
            const right = Math.max(x, origin.x);
            const top = Math.min(y, origin.y);
            const bottom = Math.max(y, origin.y);
            selection.clear();
            listing.list.forEach((file, i) => {
              const fileX = i % cols;
              const fileY = Math.floor(i / cols);
              if (fileX >= left && fileX <= right && fileY >= top && fileY <= bottom) selection.append(file);
            });
            setShiftOriginFileId(
              e.shiftKey ? (shiftOriginFileId ?? listing.list[y * cols + x].id) : listing.list[y * cols + x].id,
            );
            setTabStopKey(listing.list[y * cols + x].key);
          }}
          onFocus={(e) => {
            if (!fileAtTabStop) return;
            /*
             * Keyboard entry focuses the tab-stop card. Record its file, so that
             * the tab stop and the Shift anchor stay on it if files are later
             * inserted before it. An existing anchor is kept.
             */
            const enteringTabStop = e.target === focusFileCardRef.current;
            if (enteringTabStop && tabStopKey !== fileAtTabStop.key) setTabStopKey(fileAtTabStop.key);
            /*
             * This is so that when the grid first receives tab focus, and thus
             * no files have been selected, the file card with a tabIndex of 0 is
             * selected. This way, the selected styling acts as a focus ring.
             * Pressing the escape key will clear the selection so when the grid
             * regains focus this will then run again
             */
            if (selection.isEmpty) {
              selection.append(fileAtTabStop);
              if (enteringTabStop && shiftOriginFileId === null) setShiftOriginFileId(fileAtTabStop.id);
            }
          }}
        >
          {chunk(listing.list, cols).map((files: Array<GalleryFile>, y: number) => (
            <Box
              role="row"
              key={y}
              sx={{
                display: "contents",
              }}
            >
              {files.map((file: GalleryFile, x: number) => (
                <FileCardShell
                  key={file.key}
                  file={file}
                  index={y * cols + x}
                  cardWidthUnits={cardWidthUnits}
                  isFocusTarget={y * cols + x === tabStopIndex}
                  focusFileCardRef={focusFileCardRef}
                  prefersMoreContrast={prefersMoreContrast}
                  prefersReducedMotion={prefersReducedMotion}
                  onCardClick={onCardClick}
                  onCardFocus={onCardFocus}
                  onCardBlur={onCardBlur}
                />
              ))}
            </Box>
          ))}
        </Box>
        {listing.loadMore
          .map((loadMore) => (
            <Box
              key={null}
              sx={{
                mt: 1,
              }}
            >
              <LoadMoreButton onClick={loadMore} />
            </Box>
          ))
          .orElse(null)}
      </>
    );
  },
);
const PathAndSearch = observer(
  ({
    appliedSearchTerm,
    setAppliedSearchTerm,
    selectedSection,
    path,
    setSelectedSection,
  }: {
    appliedSearchTerm: string;
    setAppliedSearchTerm: (searchTerm: string) => void;
    selectedSection: GallerySection | null;
    path: ReadonlyArray<GalleryFile> | null;
    setSelectedSection: (section: GallerySection) => void;
  }) => {
    const { t } = useTranslation("gallery");
    const { isViewportVerySmall } = useViewportDimensions();

    /*
     * We use a copy of the search term string so that edits the user makes are
     * not immediately passed to useGalleryListing which will immediately make a
     * network call.
     */
    const [searchTerm, setSearchTerm] = React.useState("");
    React.useEffect(() => {
      setSearchTerm(appliedSearchTerm);
    }, [appliedSearchTerm]);

    /*
     * On the smallest viewports, we only show the search textfield when it is
     * requested, hiding it behind an icon button. The ref allows us to focus the
     * text field when it is opened , triggering the virtual keyboard.
     */
    const [searchOpen, setSearchOpen] = React.useState(false);
    const searchTextfield = React.useRef<HTMLInputElement | null>(null);
    if (!selectedSection) return null;
    return (
      <Grid
        container
        sx={{
          pt: "0 !important",
          flexWrap: "nowrap",
          flexDirection: searchOpen ? "column" : "row",
        }}
        spacing={1}
      >
        <Grid
          sx={{
            flexGrow: 1,
            minWidth: 0,
          }}
        >
          {path !== null && <Path section={selectedSection} path={path} setSelectedSection={setSelectedSection} />}
        </Grid>
        {isViewportVerySmall && !searchOpen && (
          <IconButtonWithTooltip
            size="small"
            onClick={() => {
              setSearchOpen(true);
              setTimeout(() => {
                searchTextfield.current?.focus();
              }, 0);
            }}
            icon={<SearchIcon />}
            title={t("mainPanel.searchThisFolder")}
            disabled={selectedSection === GALLERY_SECTION.NETWORKFILES}
          />
        )}
        {(!isViewportVerySmall || searchOpen) && (
          <Grid>
            <Paper elevation={0}>
              <form
                onSubmit={(event) => {
                  event.preventDefault();
                  setAppliedSearchTerm(searchTerm);
                }}
              >
                <TextField
                  disabled={selectedSection === GALLERY_SECTION.NETWORKFILES}
                  placeholder={t("mainPanel.searchPlaceholder")}
                  value={searchTerm}
                  onChange={({ currentTarget: { value } }) => setSearchTerm(value)}
                  sx={{
                    ...(searchOpen
                      ? {
                          width: "100%",
                        }
                      : {}),
                  }}
                  slotProps={{
                    input: {
                      startAdornment: (
                        <InputAdornment position="start">
                          <IconButton aria-label={t("mainPanel.searchPlaceholder")} size="small" edge="start">
                            <SearchIcon />
                          </IconButton>
                        </InputAdornment>
                      ),
                      endAdornment:
                        searchTerm !== "" || searchOpen ? (
                          <IconButtonWithTooltip
                            title={t("mainPanel.clearSearch")}
                            icon={
                              <CloseIcon
                                sx={{
                                  color: "standardIcon.main",
                                  height: 20,
                                  width: 20,
                                }}
                              />
                            }
                            size="small"
                            onClick={() => {
                              setSearchTerm("");
                              setAppliedSearchTerm("");
                              setSearchOpen(false);
                            }}
                          />
                        ) : null,
                    },
                    htmlInput: {
                      "aria-label": t("mainPanel.searchCurrentFolderLabel"),
                      ref: searchTextfield,
                    },
                  }}
                />
              </form>
            </Paper>
          </Grid>
        )}
      </Grid>
    );
  },
);
type GalleryMainPanelArgs = {
  selectedSection: GallerySection | null;
  path: ReadonlyArray<GalleryFile> | null;
  setSelectedSection: (section: GallerySection) => void;
  galleryListing: FetchingData.Fetched<
    | {
        tag: "empty";
        reason: string;
        refreshing: boolean;
      }
    | {
        tag: "list";
        list: ReadonlyArray<GalleryFile>;
        totalHits: number;
        loadMore: Optional<() => Promise<void>>;
        refreshing: boolean;
      }
  >;
  folderId: FetchingData.Fetched<Id>;
  refreshListing: () => Promise<void>;
  sortOrder: "DESC" | "ASC";
  orderBy: "name" | "modificationDate";
  setSortOrder: (order: "DESC" | "ASC") => void;
  setOrderBy: (orderBy: "name" | "modificationDate") => void;
  appliedSearchTerm: string;
  setAppliedSearchTerm: (term: string) => void;
};
/*
 * Module constants, so that dnd-kit's sensors, and with them every card's
 * listeners, stay the same object across renders of the panel.
 */
const POINTER_SENSOR_OPTIONS = {
  activationConstraint: {
    /*
     * This is necessary otherwise tapping gets registered as dragging
     */
    delay: 500,
    tolerance: 5,
  },
};
const KEYBOARD_SENSOR_OPTIONS = {};

/*
 * The info panels read the whole selection to build their keys, so they read
 * it in their own observers. A selection change then re-renders only them and
 * not the panel that owns the DndContext.
 */
const LargeInfoPanelForSelection = observer(() => {
  const selection = useGallerySelection();
  return (
    <InfoPanelForLargeViewports
      /*
       * When the selection changes we want to unmount the current
       * info panel and mount a new one, thereby resetting any
       * modified state. If we didn't have this key and simply
       * re-rendered then if there was and still is one file selected
       * then the new name would not match the state held by the name
       * field so the component would think that it is in a modified
       * state and should open the Save and Cancel buttons. Same
       * applies to the Description field.
       */
      key={selection.asSet().reduce((acc, f) => `${acc},${f.key}`, "")}
    />
  );
});
const SmallInfoPanelForSelection = observer(() => {
  const selection = useGallerySelection();
  /*
   * The drawer is hidden by CSS from `md` up, but it is kept mounted so that
   * its closed header and swipe-open work on small viewports. Rendering it
   * there as well would render a hidden second copy of the whole Info panel
   * on every selection. `noSsr` reads the query on the first render, so a
   * large viewport never mounts the drawer.
   */
  const isLargeViewport = useMediaQuery((theme: Theme) => theme.breakpoints.up("md"), { noSsr: true });
  if (isLargeViewport) return null;
  return selection
    .asSet()
    .only.map((file) => (
      /*
       * Same applies here, in that we want to unmount and mount a
       * new info panel when the selection changes to reset any
       * modified state.
       */
      <InfoPanelForSmallViewports key={file.key} file={file} />
    ))
    .orElse(null);
});

function GalleryMainPanel({
  selectedSection,
  path,
  setSelectedSection,
  galleryListing,
  folderId,
  refreshListing,
  sortOrder,
  orderBy,
  setSortOrder,
  setOrderBy,
  appliedSearchTerm,
  setAppliedSearchTerm,
}: GalleryMainPanelArgs): React.ReactNode {
  const mainContentRef = useLandmark("Files Listing");
  const viewportDimensions = useViewportDimensions();
  const { uploadFiles } = useGalleryActions();
  const { t } = useTranslation("gallery");
  const { trackEvent } = React.useContext(AnalyticsContext);
  const { addAlert } = React.useContext(AlertContext);
  const { onDragEnter, onDragOver, onDragLeave, onDrop, over } = useFileImportDropZone({
    onDrop: (files) => {
      void (async () => {
        const fId = FetchingData.getSuccessValue<Id>(folderId).orElseGet(() => {
          addAlert(
            mkAlert({
              variant: "error",
              message: t("mainPanel.cannotDropFiles"),
            }),
          );
          throw new Error("Unknown folder id");
        });
        await uploadFiles(fId, files);
        void refreshListing();
        if (!path) return;
        if (path.length > 0) {
          trackEvent("user:drag_uploads:file:into_current_folder");
        } else {
          trackEvent("user:drag_uploads:file:section_root", {
            section: selectedSection,
          });
        }
      })();
    },
  });
  const [viewMenuAnchorEl, setViewMenuAnchorEl] = React.useState<HTMLElement | null>(null);
  const [viewMode, _setViewMode] = useUiPreference(PREFERENCES.GALLERY_VIEW_MODE, {
    defaultValue: "grid",
  });
  const [sortMenuAnchorEl, setSortMenuAnchorEl] = React.useState<HTMLElement | null>(null);
  const { moveFiles } = useGalleryActions();
  const selection = useGallerySelection();
  const mouseSensor = useSensor(MouseSensor, POINTER_SENSOR_OPTIONS);
  const touchSensor = useSensor(TouchSensor, POINTER_SENSOR_OPTIONS);
  const keyboardSensor = useSensor(KeyboardSensor, KEYBOARD_SENSOR_OPTIONS);
  const sensors = useSensors(mouseSensor, touchSensor, keyboardSensor);
  const setViewMode = (newViewMode: "grid" | "tree" | "carousel") => {
    _setViewMode(newViewMode);
    setViewMenuAnchorEl(null);
    trackEvent("user:change:view:gallery", {
      view: newViewMode,
    });
  };
  return (
    <DialogContent
      aria-live="polite"
      sx={{
        position: "relative",
        overflowY: "hidden",
        pr: 2.5,
        ...(over
          ? {
              outline: `3px solid ${SELECTED_OR_FOCUS_BLUE}`,
              outlineOffset: "-3px",
            }
          : {}),
      }}
      onDragEnter={onDragEnter}
      onDragOver={onDragOver}
      onDragLeave={onDragLeave}
      onDrop={onDrop}
      ref={mainContentRef}
    >
      <DndContext
        sensors={sensors}
        onDragEnd={(event) => {
          if (!event.over?.data.current) return;
          const fileBeingMoved = event.active.data.current?.fileBeingMoved as GalleryFile;
          const filesBeingMoved = selection.includes(fileBeingMoved) ? selection.asSet() : new RsSet([fileBeingMoved]);
          /*
           * When tapping, holding, and then releasing on a folder onDragEnd is
           * invoked with event.over.data.current.destination.folder and
           * event.active.data.current.fileBeingMoved being the same. This
           * is clearly an unintended operation and we should not attempt
           * to move the container into itself.
           */

          const destination = event.over.data.current.destination as Destination;
          if (destination.key === "folder") {
            const destinationFolder = destination.folder;
            if (filesBeingMoved.has(destinationFolder)) return;
          }
          if (!selectedSection) return;
          void moveFiles(selectedSection, event.over.data.current.destination as Destination, filesBeingMoved).then(
            () => {
              void refreshListing();
            },
          );
        }}
      >
        <DragActiveFileProvider>
          <Grid
            container
            sx={{
              flexDirection: "column",
              height: "100%",
              flexWrap: "nowrap",
            }}
            spacing={1}
          >
            <Grid>
              <PathAndSearch
                appliedSearchTerm={appliedSearchTerm}
                setAppliedSearchTerm={setAppliedSearchTerm}
                selectedSection={selectedSection}
                path={path}
                setSelectedSection={setSelectedSection}
              />
            </Grid>
            <Grid
              sx={{
                maxWidth: "100% !important",
              }}
            >
              <Stack
                direction="row"
                spacing={0.5}
                sx={{
                  alignItems: "center",
                }}
                role="region"
                aria-label={t("mainPanel.filesListingControlsLabel")}
              >
                <ActionsMenu
                  refreshListing={refreshListing}
                  section={selectedSection}
                  folderId={folderId}
                  path={path}
                />
                <Box
                  sx={{
                    flexGrow: 1,
                  }}
                ></Box>
                <Button
                  variant="outlined"
                  size="small"
                  startIcon={<TreeIcon />}
                  onClick={(e) => {
                    setViewMenuAnchorEl(e.currentTarget);
                  }}
                  aria-haspopup="menu"
                  aria-expanded={viewMenuAnchorEl ? "true" : "false"}
                >
                  {t("mainPanel.views")}
                </Button>
                <StyledMenu
                  open={Boolean(viewMenuAnchorEl)}
                  anchorEl={viewMenuAnchorEl}
                  onClose={() => setViewMenuAnchorEl(null)}
                  slotProps={{
                    list: {
                      disablePadding: true,
                      "aria-label": t("mainPanel.viewOptionsLabel"),
                    },
                  }}
                >
                  <AccentMenuItem
                    title={t("mainPanel.gridView")}
                    subheader={t("mainPanel.gridViewDesc")}
                    backgroundColor={ACCENT_COLOR.background}
                    foregroundColor={ACCENT_COLOR.contrastText}
                    avatar={<GridIcon />}
                    onClick={() => {
                      setViewMode("grid");
                      selection.clear();
                    }}
                    current={viewMode === "grid"}
                  />
                  <AccentMenuItem
                    title={t("mainPanel.treeView")}
                    subheader={t("mainPanel.treeViewDesc")}
                    backgroundColor={ACCENT_COLOR.background}
                    foregroundColor={ACCENT_COLOR.contrastText}
                    avatar={<TreeIcon />}
                    onClick={() => {
                      setViewMode("tree");
                      selection.clear();
                    }}
                    current={viewMode === "tree"}
                  />
                  <AccentMenuItem
                    title={t("mainPanel.carouselView")}
                    subheader={t("mainPanel.carouselViewDesc")}
                    backgroundColor={ACCENT_COLOR.background}
                    foregroundColor={ACCENT_COLOR.contrastText}
                    avatar={<ViewCarouselIcon />}
                    onClick={() => {
                      setViewMode("carousel");
                      /*
                       * We don't clear the selection because we want
                       * carousel view to default to the selected file,
                       * if there is one
                       */
                    }}
                    current={viewMode === "carousel"}
                  />
                </StyledMenu>
                <Button
                  variant="outlined"
                  size="small"
                  startIcon={<SwapVertIcon />}
                  onClick={(e) => {
                    setSortMenuAnchorEl(e.currentTarget);
                  }}
                  aria-haspopup="menu"
                  aria-expanded={sortMenuAnchorEl ? "true" : "false"}
                  disabled={selectedSection === "NetworkFiles"}
                >
                  {t("mainPanel.sort")}
                </Button>
                <StyledMenu
                  open={Boolean(sortMenuAnchorEl)}
                  anchorEl={sortMenuAnchorEl}
                  onClose={() => setSortMenuAnchorEl(null)}
                  slotProps={{
                    list: {
                      disablePadding: true,
                      "aria-label": t("mainPanel.sortListingLabel"),
                    },
                  }}
                >
                  <AccentMenuItem
                    title={
                      <>
                        {t("mainPanel.sortOptions.name")}
                        {orderBy === "name" && (
                          <>
                            {" "}
                            <Box component="span" sx={{ whiteSpace: "nowrap" }}>
                              {sortOrder === "ASC"
                                ? t("mainPanel.sortStatus.nameAsc")
                                : t("mainPanel.sortStatus.nameDesc")}
                            </Box>
                          </>
                        )}
                      </>
                    }
                    subheader={match<void, string>([
                      [() => orderBy !== "name", t("mainPanel.sortActions.nameAsc")],
                      [() => sortOrder === "ASC", t("mainPanel.sortActions.nameDesc")],
                      [() => sortOrder === "DESC", t("mainPanel.sortActions.nameAsc")],
                    ])()}
                    backgroundColor={ACCENT_COLOR.background}
                    foregroundColor={ACCENT_COLOR.contrastText}
                    avatar={match<void, React.ReactNode>([
                      [() => orderBy !== "name", <HorizontalRuleIcon key={null} />],
                      [() => sortOrder === "ASC", <ArrowDownwardIcon key={null} />],
                      [() => sortOrder === "DESC", <ArrowUpwardIcon key={null} />],
                    ])()}
                    onClick={() => {
                      setSortMenuAnchorEl(null);
                      let newSortOrder: "ASC" | "DESC" = "ASC";
                      if (orderBy === "name" && sortOrder === "ASC") newSortOrder = "DESC";
                      setSortOrder(newSortOrder);
                      setOrderBy("name");
                      trackEvent("user:change:sorting:gallery", {
                        sortOrder: newSortOrder,
                        orderBy: "name",
                      });
                    }}
                    current={orderBy === "name"}
                  />
                  <AccentMenuItem
                    title={
                      <>
                        {t("mainPanel.sortOptions.modificationDate")}
                        {orderBy === "modificationDate" && (
                          <>
                            {" "}
                            <Box component="span" sx={{ whiteSpace: "nowrap" }}>
                              {sortOrder === "ASC"
                                ? t("mainPanel.sortStatus.modificationDateAsc")
                                : t("mainPanel.sortStatus.modificationDateDesc")}
                            </Box>
                          </>
                        )}
                      </>
                    }
                    subheader={match<void, string>([
                      [() => orderBy !== "modificationDate", t("mainPanel.sortActions.modificationDateAsc")],
                      [() => sortOrder === "ASC", t("mainPanel.sortActions.modificationDateDesc")],
                      [() => sortOrder === "DESC", t("mainPanel.sortActions.modificationDateAsc")],
                    ])()}
                    backgroundColor={ACCENT_COLOR.background}
                    foregroundColor={ACCENT_COLOR.contrastText}
                    avatar={match<void, React.ReactNode>([
                      [() => orderBy !== "modificationDate", <HorizontalRuleIcon key={null} />],
                      [() => sortOrder === "ASC", <ArrowDownwardIcon key={null} />],
                      [() => sortOrder === "DESC", <ArrowUpwardIcon key={null} />],
                    ])()}
                    onClick={() => {
                      setSortMenuAnchorEl(null);
                      let newSortOrder: "ASC" | "DESC" = "ASC";
                      if (orderBy === "modificationDate" && sortOrder === "ASC") newSortOrder = "DESC";
                      setSortOrder(newSortOrder);
                      setOrderBy("modificationDate");
                      trackEvent("user:change:sorting:gallery", {
                        sortOrder: newSortOrder,
                        orderBy: "modificationDate",
                      });
                    }}
                    current={orderBy === "modificationDate"}
                  />
                </StyledMenu>
              </Stack>
            </Grid>
            <Grid
              sx={{
                display: {
                  xs: "none",
                  md: "block",
                },
              }}
            >
              <Divider orientation="horizontal" />
            </Grid>
            <Grid
              container
              direction="row"
              sx={{
                flexGrow: "1",
                flexWrap: "nowrap",
                /*
                 * This removes the gap between the listing and info panel and
                 * the divider so that the vertical divider separating the
                 * listing from the info panel reaches up and touches the
                 * horizontal one above. The listing and info panel then add
                 * their own whitespace.
                 */
                pt: "0 !important",
                minHeight: 0,
                /*
                 * This prevents content from being hidden underneath the
                 * floating info panel. 136px was found by visual inspection.
                 */
                maxHeight: viewportDimensions.isViewportSmall && !selection.isEmpty ? "calc(100% - 136px)" : "100%",
              }}
            >
              <Grid
                sx={{
                  flexGrow: 1,
                  overflowY: "auto",
                  userSelect: "none",
                  mt: 1,
                }}
                role="region"
                aria-label={t("mainPanel.filesListingLabel")}
                size={{
                  md: 7,
                  lg: 8,
                  xl: 9,
                }}
              >
                <Grid
                  sx={{
                    flexGrow: 1,
                    overflowY: "auto",
                    mt: 1,
                    userSelect: "none",
                  }}
                >
                  {viewMode === "tree" &&
                    FetchingData.match(galleryListing, {
                      loading: () => <></>,
                      error: (error) => <>{error}</>,
                      success: (listing) =>
                        selectedSection === null || path === null ? (
                          // biome-ignore lint/complexity/noUselessFragments: initial biome migration
                          <></>
                        ) : (
                          <TreeView
                            listing={listing}
                            path={path}
                            selectedSection={selectedSection}
                            refreshListing={refreshListing}
                            sortOrder={sortOrder}
                            orderBy={orderBy}
                            foldersOnly={false}
                          />
                        ),
                    })}
                  {viewMode === "grid" &&
                    FetchingData.match(galleryListing, {
                      loading: () => <></>,
                      error: (error) => <>{error}</>,
                      success: (listing) => <GridView listing={listing} />,
                    })}
                  {viewMode === "carousel" &&
                    FetchingData.match(galleryListing, {
                      loading: () => <></>,
                      error: (error) => <>{error}</>,
                      success: (listing) => <Carousel listing={listing} />,
                    })}
                </Grid>
              </Grid>
              <Grid
                sx={{
                  mx: 1.5,
                  display: {
                    xs: "none",
                    md: "block",
                  },
                }}
              >
                <Divider orientation="vertical" />
              </Grid>
              <Grid
                sx={{
                  display: {
                    xs: "none",
                    md: "block",
                  },
                  overflowX: "hidden",
                  overflowY: "auto",
                  mt: 0.75,
                }}
                role="region"
                aria-label={t("mainPanel.infoPanelLabel")}
                size={{
                  md: 5,
                  lg: 4,
                  xl: 3,
                }}
              >
                <LargeInfoPanelForSelection />
              </Grid>
              <SmallInfoPanelForSelection />
            </Grid>
          </Grid>
          <DragOverlay>
            <DragOverlayContents />
          </DragOverlay>
          <DragCancelFab />
        </DragActiveFileProvider>
      </DndContext>
    </DialogContent>
  );
}

/**
 * This component constitues most of the Gallery page, including the section
 * title, the breadcrumbs, the menus and buttons for controlling the listing,
 * the listing of files itself, the info panel, and the dropzone for dragging
 * in files from outside the browser.
 */
export default observer(GalleryMainPanel);
