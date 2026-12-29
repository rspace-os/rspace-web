import PrintIcon from "@mui/icons-material/Print";
import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import DialogActions from "@mui/material/DialogActions";
import DialogContent from "@mui/material/DialogContent";
import DialogTitle from "@mui/material/DialogTitle";
import Grid from "@mui/material/Grid";
import IconButton from "@mui/material/IconButton";
import Portal from "@mui/material/Portal";
import Slide from "@mui/material/Slide";
import TextField from "@mui/material/TextField";
import Typography from "@mui/material/Typography";
import { Observer, observer } from "mobx-react-lite";
import type React from "react";
import { forwardRef, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { helpDocsArticleUrl } from "@/modules/common/i18n/TransRichText";
import Analytics from "../../components/Analytics";
import Confirm from "../../components/Confirm";
import CustomTooltip from "../../components/CustomTooltip";
import { Dialog } from "../../components/DialogBoundary";
import ErrorBoundary from "../../components/ErrorBoundary";
import HelpLinkIcon from "../../components/HelpLinkIcon";
import ValidatingSubmitButton, { IsInvalid, IsValid } from "../../components/ValidatingSubmitButton";
import WarningBar from "../../components/WarningBar";
import Alerts from "../../Inventory/components/Alerts";
import { defaultExportOptions } from "../../Inventory/components/Export/ExportDialog";
import Exporter from "../../Inventory/components/Export/Exporter";
import { useIsSingleColumnLayout } from "../../Inventory/components/Layout/Layout2x1";
import InventoryPicker from "../../Inventory/components/Picker/Picker";
import type { ExportOptions } from "../../stores/definitions/Search";
import { hasLocation } from "../../stores/models/HasLocation";
import type { ListOfMaterials } from "../../stores/models/MaterialsModel";
import getRootStore from "../../stores/stores/getRootStore";
import useStores from "../../stores/use-stores";
import { showToastWhilstPending } from "../../util/alerts";
import { preventEventBubbling } from "../../util/Util";
import MaterialsTable from "./MaterialsTable";
import PopoutPrintIcon from "./PopoutPrintIcon";

type CardWrapperArgs = {
  children: React.ReactNode;
};

const barWrapperSx = {
  display: "flex",
  alignSelf: "center",
  width: "95%",
  flexDirection: "column",
  alignItems: "center",
};

const spacedBetweenRowSx = {
  display: "flex",
  flexDirection: "row",
  justifyContent: "space-between",
  width: "100%",
};

const disabledBlackInputSx = {
  "& input": {
    color: "black",
  },
};

const textFieldSx = {
  mx: 0.5,
  fontWeight: "normal",
};

const hideWhenPrintingSx = {
  "@media print": { display: "none" },
};

const disableBackgroundSx = (openSlide: boolean) => ({
  transition: "all 225ms ease-in-out",
  filter: openSlide ? "grayscale(1) opacity(0.3)" : "none",
  pointerEvents: openSlide ? "none" : "unset",
});

const CardWrapper = forwardRef<React.ElementRef<typeof Grid>, CardWrapperArgs & React.ComponentProps<typeof Grid>>(
  ({ children, className, ...gridProps }, ref) => {
    const isSingleColumnLayout = useIsSingleColumnLayout();

    return (
      <Observer>
        {() => (
          <Grid
            {...gridProps}
            sx={{
              position: "absolute",
              right: 0,
              top: 0,
              bottom: 0,
              zIndex: 100,
              width: "100%",
            }}
            className={className}
            ref={ref}
            onClick={preventEventBubbling()}
            size={isSingleColumnLayout ? 12 : 9}
          >
            {children}
          </Grid>
        )}
      </Observer>
    );
  },
);

CardWrapper.displayName = "CardWrapper";

function BigButton({
  icon,
  onClick,
  label,
}: {
  onClick: () => void;
  icon: React.ReactNode;
  label: string;
}): React.ReactNode {
  return (
    <IconButton
      component="div"
      aria-label={label}
      size="small"
      color="primary"
      onClick={onClick}
      sx={{
        p: 0,
        cursor: "pointer",
        m: 0.25,
        "& svg": { width: "2rem", height: "2rem" },
      }}
    >
      {icon}
    </IconButton>
  );
}

const MetadataBar = observer(
  ({
    currentList,
    canEdit,
    isSingleColumn,
  }: {
    currentList: ListOfMaterials | null | undefined;
    canEdit: boolean;
    isSingleColumn: boolean;
  }) => {
    const { t } = useTranslation("inventory");

    return (
      <Box sx={[barWrapperSx, { mb: isSingleColumn ? 2 : 0.5 }]}>
        <Box sx={spacedBetweenRowSx}>
          <TextField
            variant="standard"
            sx={[textFieldSx, !canEdit && disabledBlackInputSx, { flex: 5 }]}
            label={t("materialsListing.metadata.name")}
            margin="dense"
            value={currentList?.name ?? ""}
            onChange={(e) => currentList?.setName(e.target.value)}
            disabled={!canEdit}
            error={(currentList?.name ?? "").length > 255}
            helperText={`${(currentList?.name ?? "").length} / 255`}
          />
          <TextField
            variant="standard"
            sx={[textFieldSx, { flex: 1 }]}
            label={t("materialsListing.metadata.id")}
            margin="dense"
            value={currentList?.id ?? "-"}
            disabled
          />
        </Box>
        <TextField
          variant="standard"
          sx={[textFieldSx, !canEdit && disabledBlackInputSx]}
          fullWidth
          multiline
          label={t("materialsListing.metadata.description")}
          margin="dense"
          value={currentList?.description ?? ""}
          onChange={(e) => currentList?.setDescription(e.target.value)}
          disabled={!canEdit}
          error={(currentList?.description ?? "").length > 255}
          helperText={`${(currentList?.description ?? "").length} / 255`}
        />
      </Box>
    );
  },
);

const ActionsBar = observer(
  ({
    setOpenPicker,
    currentList,
    standalonePage,
    onOpenStandalone,
    canEdit,
  }: {
    setOpenPicker: (open: boolean) => void;
    currentList: ListOfMaterials | null | undefined;
    standalonePage: boolean;
    onOpenStandalone: () => void;
    canEdit: boolean;
  }) => {
    const { moveStore, materialsStore } = useStores();
    const { t } = useTranslation(["inventory", "common"]);
    const anyDataInList = (currentList?.materials.length ?? -1) > 0;
    const originalList = materialsStore.originalList;
    const canEditQuantities = currentList?.canEditQuantities;
    const editingMode = currentList?.editingMode;
    const currentUser = getRootStore().peopleStore.currentUser;

    const allOnBench =
      currentUser === null
        ? false
        : (currentList?.materials.every((m) => {
            return hasLocation(m.invRec)
              .map((r) => currentUser && r.isDirectlyOnWorkbenchOfUser(currentUser))
              .orElse(true);
          }) ?? false);

    const moveAllToBenchValidation = () => {
      if (currentList?.materials.length === 0) return IsInvalid(t("materialsListing.actions.move.none"));
      if (originalList && !currentList?.isEqual(originalList))
        return IsInvalid(t("materialsListing.actions.move.unsavedChanges"));
      if (allOnBench) return IsInvalid(t("materialsListing.actions.move.alreadyOnBench"));
      return IsValid();
    };

    return (
      <Grid container spacing={2} sx={{ ...hideWhenPrintingSx, mb: 1 }}>
        <Grid>
          <Button
            color="primary"
            variant="contained"
            disableElevation
            onClick={preventEventBubbling<React.MouseEvent<HTMLButtonElement>>(() => {
              setOpenPicker(true);
            })}
            disabled={!canEdit}
          >
            {t("materialsListing.actions.addItems")}
          </Button>
        </Grid>
        <Grid>
          <Button
            color="primary"
            variant="contained"
            disableElevation
            onClick={preventEventBubbling<React.MouseEvent<HTMLButtonElement>>(() => {
              currentList?.setEditingMode(!editingMode);
            })}
            disabled={!canEditQuantities}
          >
            {editingMode
              ? t("materialsListing.actions.closeQuantityEditor")
              : t("materialsListing.actions.editQuantities")}
          </Button>
        </Grid>
        <Grid>
          <ValidatingSubmitButton
            onClick={() => {
              void (async () => {
                if (currentList) {
                  await currentList.moveAllToBench();
                }
              })();
            }}
            loading={moveStore.submitting === "TO-OTHER"}
            validationResult={moveAllToBenchValidation()}
            color="primary"
          >
            {t("materialsListing.actions.moveAllToBench")}
          </ValidatingSubmitButton>
        </Grid>
        {!standalonePage && currentList?.id !== null && (
          <Grid>
            <CustomTooltip title={t("materialsListing.actions.viewInNewTab")}>
              <BigButton
                icon={<PopoutPrintIcon />}
                onClick={onOpenStandalone}
                label={t("materialsListing.actions.viewInNewTab")}
              />
            </CustomTooltip>
          </Grid>
        )}
        {standalonePage && (
          <Grid>
            <BigButton
              icon={<PrintIcon />}
              onClick={() => {
                window.print();
              }}
              label={t("common:toolbar.print")}
            />
          </Grid>
        )}
        {anyDataInList && (
          <Grid>
            <Typography variant="inherit" component="p" sx={{ margin: 0 }}>
              {t("materialsListing.actions.editTip")}
            </Typography>
          </Grid>
        )}
      </Grid>
    );
  },
);

type DialogArgs = {
  open: boolean;
  setOpen: (open: boolean) => void;
  standalonePage?: boolean;
};

function MaterialsDialog({ open, setOpen, standalonePage = false }: DialogArgs): React.ReactNode {
  const { materialsStore } = useStores();
  const { t } = useTranslation(["inventory", "common"]);
  const isSingleColumn = useIsSingleColumnLayout();
  const fullScreen = isSingleColumn || standalonePage;

  const [openPicker, setOpenPicker] = useState<boolean>(false);
  const [openExporter, setOpenExporter] = useState<boolean>(false);

  const openSlide = openPicker || openExporter;

  const currentList = materialsStore.currentList;
  const isListNew = materialsStore.isListNew;
  const isListExisting = materialsStore.isListExisting;
  const isListValid = materialsStore.isListValid;
  const isListLoading = currentList?.loading ?? true;
  const isUnchanged = materialsStore.isCurrentListUnchanged;
  const canEdit = Boolean(currentList?.canEdit);

  const [exportOptions, setExportOptions] = useState<ExportOptions>(
    defaultExportOptions(
      currentList?.materials.map((m) => m.invRec),
      "listOfMaterials",
    ),
  );

  const refetch = () => {
    if (currentList) void materialsStore.getFieldMaterialsListings(currentList.elnFieldId);
  };

  useEffect(() => {
    if (currentList?.pickerSearch) {
      currentList.pickerSearch.fetcher.resetFetcher();
      void currentList.pickerSearch.fetcher.performInitialSearch({
        resultType: "SUBSAMPLE",
      });
    }
  }, [openPicker]);

  const confirmListDeletion = async () => {
    if (currentList) {
      const deletionConfirmed = await currentList.delete();

      if (deletionConfirmed) {
        materialsStore.setCurrentList(undefined);
        refetch();
        // if inside pop-out window, tell parent that delete occurred
        const opener = window.opener as Window | null;
        if (opener) opener.postMessage("deleted", window.origin);
        setOpen(false);
      }
    }
  };

  // One message handler per pop-out window, each bound to the list that window shows.
  const popOutHandlers = useRef(new Map<Window, (event: MessageEvent) => void>());
  const deletedListIds = useRef(new Set<number>());

  const removePopOutHandler = (popup: Window) => {
    const handler = popOutHandlers.current.get(popup);
    if (handler) window.removeEventListener("message", handler);
    popOutHandlers.current.delete(popup);
  };

  useEffect(() => {
    const handlers = popOutHandlers.current;
    return () => {
      for (const handler of handlers.values()) window.removeEventListener("message", handler);
      handlers.clear();
    };
  }, []);

  const onOpenStandalone = () => {
    if (!currentList?.id) throw new Error("List must have an id.");
    const listId = currentList.id;
    const elnFieldId = currentList.elnFieldId;
    const popup = window.open(`${location.origin}/listOfMaterials/${listId}`);
    if (!popup) return;

    // A closed pop-out has already sent its "closing" message.
    for (const other of [...popOutHandlers.current.keys()]) {
      if (other.closed) removePopOutHandler(other);
    }

    const handler = ({ origin, source, data }: MessageEvent) => {
      // checking origin is a vital security check
      if (origin !== window.origin || source !== popup) return;
      switch (data) {
        case "closing":
          if (deletedListIds.current.has(listId)) break;
          void materialsStore.getMaterialsListing(listId, { makeCurrent: false }).then((lom) => {
            // Apply the result to what is selected when it arrives, not when it was requested.
            if (deletedListIds.current.has(listId)) return;
            if (materialsStore.currentList?.id === listId) {
              materialsStore.setCurrentList(lom);
            } else if (materialsStore.fieldLists.get(elnFieldId)?.some((l) => l.id === listId)) {
              materialsStore.replaceListInField(lom, elnFieldId);
            }
          });
          break;
        case "deleted":
          deletedListIds.current.add(listId);
          removePopOutHandler(popup);
          if (materialsStore.currentList?.id === listId) {
            materialsStore.setCurrentList(undefined);
            setOpen(false);
          }
          void materialsStore.getFieldMaterialsListings(elnFieldId);
          break;
      }
    };
    popOutHandlers.current.set(popup, handler);
    window.addEventListener("message", handler);
  };

  return (
    <Analytics>
      <ErrorBoundary topOfViewport>
        <Portal>
          <Alerts>
            <Dialog
              onClose={() => {
                materialsStore.setCurrentList(materialsStore.originalList);
                setOpen(false);
              }}
              open={open}
              maxWidth="lg"
              fullWidth
              fullScreen={fullScreen}
              slotProps={{
                paper: {
                  sx: {
                    overflow: "hidden",
                    // Prevent the Intercom button from overlapping the dialog.
                    maxHeight: fullScreen ? "unset" : "86vh",
                    // Keep the picker tall enough to display an empty list.
                    minHeight: "86vh",
                  },
                },
              }}
              onClick={() => {
                setOpenPicker(false);
                setOpenExporter(false);
              }}
            >
              <DialogTitle sx={{ pb: 0.5 }}>
                {currentList?.id === undefined
                  ? t("materialsListing.dialog.newTitle")
                  : t("materialsListing.dialog.title")}{" "}
                <HelpLinkIcon
                  link={helpDocsArticleUrl("listOfMaterials")}
                  title={t("materialsListing.dialog.helpTitle")}
                />
                {!isSingleColumn && <MetadataBar currentList={currentList} canEdit={canEdit} isSingleColumn={false} />}
              </DialogTitle>
              <DialogContent
                sx={{
                  overscrollBehavior: "contain",
                  WebkitOverflowScrolling: "unset",
                }}
              >
                <Grid container>
                  <Grid sx={disableBackgroundSx(openSlide)} size={12}>
                    {isSingleColumn && (
                      <MetadataBar currentList={currentList} canEdit={canEdit} isSingleColumn={isSingleColumn} />
                    )}
                    <ActionsBar
                      setOpenPicker={setOpenPicker}
                      currentList={currentList}
                      standalonePage={standalonePage}
                      onOpenStandalone={onOpenStandalone}
                      canEdit={canEdit}
                    />
                    {currentList && (
                      <MaterialsTable
                        list={currentList}
                        isSingleColumn={isSingleColumn}
                        onRemove={(mat) => currentList.removeMaterial(mat)}
                        canEdit={canEdit}
                      />
                    )}
                    {currentList && currentList.materials.length === 0 && (
                      <Typography component="div" variant="body2" color="textPrimary" align="center">
                        {t("materialsListing.dialog.emptyList")}
                      </Typography>
                    )}
                  </Grid>
                  <Slide in={openSlide} direction="left">
                    <CardWrapper>
                      {openPicker && currentList?.pickerSearch && (
                        <InventoryPicker
                          elevation={6}
                          onAddition={(additions) => {
                            if (currentList) {
                              currentList.addMaterials(additions);
                            }
                            setOpenPicker(false);
                          }}
                          search={currentList.pickerSearch}
                          header={t("materialsListing.dialog.pickInventoryItems")}
                          showActions
                        />
                      )}
                      {openExporter && currentList && (
                        <Exporter
                          elevation={6}
                          header={t("materialsListing.dialog.exportOptions")}
                          showActions
                          selectedResults={currentList.materials.map((m) => m.invRec)}
                          setOpenExporter={setOpenExporter}
                          exportOptions={exportOptions}
                          setExportOptions={setExportOptions}
                          onExport={() => {
                            void currentList.export(exportOptions);
                            setOpenExporter(false);
                          }}
                        />
                      )}
                    </CardWrapper>
                  </Slide>
                </Grid>
              </DialogContent>
              {!materialsStore.isCurrentListUnchanged && (
                <Box sx={{ mr: 3 }}>
                  <WarningBar />
                </Box>
              )}
              <DialogActions sx={[barWrapperSx, disableBackgroundSx(openSlide), hideWhenPrintingSx]}>
                <Box sx={spacedBetweenRowSx}>
                  <Button
                    color="primary"
                    variant="contained"
                    disableElevation
                    onClick={preventEventBubbling<React.MouseEvent<HTMLButtonElement>>(() => {
                      void (async () => {
                        if (currentList) {
                          const changed = materialsStore.hasListChanged;
                          if (changed) {
                            await showToastWhilstPending(
                              t("materialsListing.dialog.savingChanges"),
                              currentList.update(),
                            );
                            materialsStore.setCurrentList(currentList);
                            refetch();
                          }
                          setOpenExporter(true);
                        }
                      })();
                    })}
                    disabled={!isListExisting || !isListValid}
                  >
                    {t("materialsListing.actions.export")}
                  </Button>
                  {isListExisting && (
                    <Button
                      sx={[{ color: "warningRed" }, { mx: 1 }]}
                      disableElevation
                      onClick={() => void confirmListDeletion()}
                      disabled={!canEdit}
                    >
                      {t("materialsListing.actions.deleteList")}
                    </Button>
                  )}
                  <div>
                    <Button
                      sx={{ mx: 1 }}
                      onClick={
                        isUnchanged
                          ? () => setOpen(false)
                          : () => {
                              materialsStore.setCurrentList(materialsStore.originalList);
                              if (isListNew) setOpen(false);
                            }
                      }
                    >
                      {isUnchanged ? t("common:actions.close") : t("common:actions.cancel")}
                    </Button>
                    <ValidatingSubmitButton
                      onClick={() => {
                        void (async () => {
                          if (currentList && isListValid) {
                            if (isListNew) {
                              await showToastWhilstPending(
                                t("materialsListing.dialog.creatingList"),
                                currentList.create(),
                              );
                            }
                            if (isListExisting) {
                              const changed = materialsStore.hasListChanged;
                              if (changed)
                                await showToastWhilstPending(
                                  t("materialsListing.dialog.updatingList"),
                                  currentList.update(),
                                );
                            }
                            materialsStore.setCurrentList(currentList);
                            refetch();
                          }
                        })();
                      }}
                      loading={isListLoading}
                      validationResult={materialsStore.cantSaveCurrentList}
                    >
                      {t("common:actions.save")}
                    </ValidatingSubmitButton>
                  </div>
                </Box>
              </DialogActions>
              <Confirm />
            </Dialog>
          </Alerts>
        </Portal>
      </ErrorBoundary>
    </Analytics>
  );
}

export default observer(MaterialsDialog);
