import { faVial } from "@fortawesome/free-solid-svg-icons/faVial";
import { FontAwesomeIcon } from "@fortawesome/react-fontawesome";
import Badge from "@mui/material/Badge";
import Box from "@mui/material/Box";
import CircularProgress from "@mui/material/CircularProgress";
import ClickAwayListener from "@mui/material/ClickAwayListener";
import Dialog from "@mui/material/Dialog";
import DialogContent from "@mui/material/DialogContent";
import Fab from "@mui/material/Fab";
import Grow from "@mui/material/Grow";
import MenuItem from "@mui/material/MenuItem";
import MenuList from "@mui/material/MenuList";
import Paper from "@mui/material/Paper";
import Popper from "@mui/material/Popper";
import { ThemeProvider } from "@mui/material/styles";
import Typography from "@mui/material/Typography";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { observer } from "mobx-react-lite";
import React, { Suspense, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import createAccentedTheme from "../../accentedTheme";
import { ACCENT_COLOR as INVENTORY_COLOR } from "../../assets/branding/rspace/inventory";
import AlwaysNewWindowNavigationContext from "../../components/AlwaysNewWindowNavigationContext";
import ErrorBoundary from "../../components/ErrorBoundary";
import Alerts from "../../Inventory/components/Alerts";
import AnalyticsContext from "../../stores/contexts/Analytics";
import type { ElnFieldId } from "../../stores/models/MaterialsModel";
import useStores from "../../stores/use-stores";
import materialTheme from "../../theme";
import PrintedMaterialsListing from "./PrintedMaterialsListing";

export const FAB_SIZE = 48;

const loadMaterialsDialog = () => import("./MaterialsDialog");
const MaterialsDialog = React.lazy(loadMaterialsDialog);
const prefetchMaterialsDialog = () => {
  loadMaterialsDialog().catch((error: unknown) => {
    console.error("Could not prefetch the List of Materials dialog", error);
  });
};

/**
 * A modal placeholder while the dialog's code loads. Being modal, it keeps the opener that started the load in charge:
 * the openers of other fields share the current list and cannot be used until the dialog is shown or fails to load.
 */
function MaterialsDialogLoading() {
  const { t } = useTranslation("inventory");
  const labelId = React.useId();
  return (
    <Dialog open aria-labelledby={labelId}>
      <DialogContent sx={{ display: "flex", alignItems: "center", gap: 2 }}>
        <CircularProgress size={24} aria-labelledby={labelId} />
        <Typography id={labelId}>{t("materialsListing.launcher.loadingDialog")}</Typography>
      </DialogContent>
    </Dialog>
  );
}

/**
 * The dialog pulls in the Inventory picker and exporter, so it is fetched when the user first points at an opener
 * and rendered only once it has been opened.
 */
function LazyMaterialsDialog({ open, setOpen }: { open: boolean; setOpen: (value: boolean) => void }) {
  const [opened, setOpened] = useState(open);
  if (open && !opened) setOpened(true);
  if (!opened) return null;
  return (
    <ThemeProvider theme={createAccentedTheme(INVENTORY_COLOR)}>
      <ErrorBoundary topOfViewport>
        <Suspense fallback={<MaterialsDialogLoading />}>
          <MaterialsDialog open={open} setOpen={setOpen} />
        </Suspense>
      </ErrorBoundary>
    </ThemeProvider>
  );
}

const itemTextSx = {
  whiteSpace: "nowrap",
  overflow: "hidden",
  textOverflow: "ellipsis",
  width: "240px",
} as const;

const MaterialsLauncher = observer(
  ({ elnFieldId, fabRightPadding }: { elnFieldId: ElnFieldId; fabRightPadding: number }) => {
    const { materialsStore } = useStores();
    const { t } = useTranslation("inventory");
    const { trackEvent } = React.useContext(AnalyticsContext);

    const [showMenu, setShowMenu] = useState(false);
    const [showDialog, _setShowDialog] = useState(false);
    const [anchorEl, setAnchorEl] = useState<HTMLElement | null>(null);
    const setShowDialog = (value: boolean) => {
      _setShowDialog(value);
      window.dispatchEvent(new CustomEvent("listOfMaterialsOpened"));
    };

    const handleClose = () => setShowMenu(false);

    const fieldListings = materialsStore.fieldLists.get(elnFieldId);
    const fieldListCount = fieldListings?.length;
    return (
      <>
        <PrintedMaterialsListing listsOfMaterials={materialsStore.fieldLists.get(elnFieldId) ?? []} />
        <Box
          sx={{
            position: "absolute",
            top: FAB_SIZE,
            right: fabRightPadding,
            bottom: FAB_SIZE,
            pointerEvents: "none",
            "@media print": {
              display: "none",
            },
          }}
        >
          {typeof fieldListCount === "number" && fieldListCount > 0 && (
            <>
              <Fab
                disabled={!materialsStore.canEdit && fieldListCount === 0}
                color="callToAction"
                onClick={({ currentTarget }) => {
                  trackEvent("user:open:menu:list_of_materials", {
                    fieldListCount,
                  });
                  setShowMenu(true);
                  setAnchorEl(currentTarget);
                }}
                onMouseEnter={prefetchMaterialsDialog}
                onFocus={prefetchMaterialsDialog}
                size="medium"
                // zIndex 1 so it appears above the TinyMCE Editor's header
                sx={{ position: "sticky", top: FAB_SIZE, zIndex: 1, pointerEvents: "auto" }}
                aria-label={t("materialsListing.launcher.showAssociatedLists")}
                aria-haspopup="menu"
              >
                <Badge
                  badgeContent={fieldListCount}
                  color="callToAction"
                  sx={{ top: FAB_SIZE, zIndex: 1, position: "initial" }}
                  slotProps={{ badge: { style: { transform: "none" } } }}
                />
                <FontAwesomeIcon icon={faVial} size="sm" />
              </Fab>
              <Popper
                open={showMenu}
                anchorEl={anchorEl}
                transition
                disablePortal
                placement="left"
                sx={{
                  zIndex: 1,
                  pointerEvents: "auto",
                }}
              >
                {({ TransitionProps }) => (
                  <Grow {...TransitionProps} style={{ transformOrigin: "center right" }}>
                    <Paper
                      sx={{
                        maxHeight: "calc(100vh - 16px)",
                        overflowY: "auto",
                        marginBottom: "8px",
                      }}
                    >
                      <ClickAwayListener onClickAway={handleClose}>
                        <MenuList>
                          {fieldListings?.map((list, i) => (
                            <MenuItem
                              sx={{ display: "flex", flexDirection: "column" }}
                              key={i}
                              onClick={() => {
                                trackEvent("user:open:list_of_materials");
                                materialsStore.setCurrentList(list);
                                setShowDialog(true);
                                handleClose();
                              }}
                            >
                              <Typography variant="inherit" component="span" sx={itemTextSx}>
                                {`${i + 1}: ${list.name}`}
                              </Typography>
                              <Typography variant="inherit" component="em" sx={itemTextSx}>
                                {list.description}
                              </Typography>
                            </MenuItem>
                          ))}
                        </MenuList>
                      </ClickAwayListener>
                    </Paper>
                  </Grow>
                )}
              </Popper>
            </>
          )}

          <LazyMaterialsDialog open={showDialog} setOpen={setShowDialog} />
        </Box>
      </>
    );
  },
);

type MaterialsListingArgs = {
  elnFieldId: string;
  canEdit: boolean | null;
  fabRightPadding: number;
};

export const MaterialsListing = observer(({ elnFieldId, canEdit, fabRightPadding }: MaterialsListingArgs) => {
  const { materialsStore } = useStores();
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    materialsStore.canEdit = canEdit;
  }, [canEdit]);

  useEffect(() => {
    materialsStore
      .setup()
      .then(() => setLoading(false))
      .catch((e) => console.error(e));
  }, []);

  useEffect(() => {
    if (!loading) void materialsStore.getFieldMaterialsListings(parseInt(elnFieldId, 10));
  }, [loading]);

  return !loading ? (
    <StyledEngineProvider injectFirst enableCssLayer>
      <ThemeProvider theme={materialTheme}>
        <AlwaysNewWindowNavigationContext>
          <Alerts>
            {materialsStore.fieldLists.has(parseInt(elnFieldId, 10)) && (
              <MaterialsLauncher elnFieldId={parseInt(elnFieldId, 10)} fabRightPadding={fabRightPadding} />
            )}
          </Alerts>
        </AlwaysNewWindowNavigationContext>
      </ThemeProvider>
    </StyledEngineProvider>
  ) : null;
});

type NewMaterialsListingArgs = {
  elnFieldId: string;
};

export const NewMaterialsListing = observer(({ elnFieldId }: NewMaterialsListingArgs) => {
  const { materialsStore } = useStores();
  const { t } = useTranslation("inventory");
  const { trackEvent } = React.useContext(AnalyticsContext);
  const [showDialog, _setShowDialog] = useState(false);
  const setShowDialog = (value: boolean) => {
    _setShowDialog(value);
    window.dispatchEvent(new CustomEvent("listOfMaterialsOpened"));
  };
  return (
    <Box sx={{ "@media print": { display: "none" } }}>
      <StyledEngineProvider injectFirst enableCssLayer>
        <ThemeProvider theme={materialTheme}>
          <AlwaysNewWindowNavigationContext>
            <Alerts>
              <div className="bootstrap-custom-flat">
                {/** biome-ignore lint/a11y/useButtonType: initial biome migration */}
                <button
                  className="btn btn-default"
                  style={{
                    float: "right",
                    marginRight: "8px",
                  }}
                  onMouseEnter={prefetchMaterialsDialog}
                  onFocus={prefetchMaterialsDialog}
                  onClick={({ currentTarget }) => {
                    trackEvent("user:create:list_of_materials");
                    setShowDialog(true);
                    currentTarget.blur();
                    materialsStore.newListOfMaterials(parseInt(elnFieldId, 10));
                  }}
                >
                  {t("materialsListing.launcher.newList")}
                </button>
                <LazyMaterialsDialog open={showDialog} setOpen={setShowDialog} />
              </div>
            </Alerts>
          </AlwaysNewWindowNavigationContext>
        </ThemeProvider>
      </StyledEngineProvider>
    </Box>
  );
});
