import Dialog from "@mui/material/Dialog";
import DialogTitle from "@mui/material/DialogTitle";
import { ThemeProvider } from "@mui/material/styles";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { useStore } from "@tanstack/react-form";
import React, { startTransition, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import axios, { isAxiosError } from "@/common/axios";
import ExportDialogRaid from "@/Export/ExportDialogRaid";
import { useOauthTokenQuery } from "@/modules/common/hooks/auth";
import type { GroupInfo } from "@/modules/groups/schema";
import { useRaidIntegrationInfoAjaxQuery } from "@/modules/raid/queries";
import { getRaidExportEligibility } from "@/modules/raid/services/export";
import { useCommonGroupsShareListingQuery } from "@/modules/share/queries";
import Confirm from "../components/ConfirmProvider";
import useViewportDimensions from "../hooks/browser/useViewportDimensions";
import AlertContext, { mkAlert } from "../stores/contexts/Alert";
import AnalyticsContext from "../stores/contexts/Analytics";
import materialTheme from "../theme";
import type { ExportSelection, PageSize } from "./common";
import ExportFileStore, { useFileStoreExportConfirmation } from "./ExportFileStore";
import ExportRepo, { repositoryFormValidator } from "./ExportRepo";
import { type ExportConfig, type ExportFormValues, tagsRequestKey, useExportForm, validateWith } from "./exportForm";
import FormatChoice from "./FormatChoice";
import FormatSpecificOptions, { exportDetailsSchema } from "./FormatSpecificOptions";
import { fetchExportTags } from "./fetchExportTags";
import { buildRepositoryConfig, tagsAfterLoad } from "./repositories/buildRepositoryConfig";
import type { RepoDetails, RepositoryForm } from "./repositories/common";
import type { Tag } from "./repositories/Tags";
import WizardFrame from "./WizardFrame";
import { appendPane, getIndexOfPane, getPaneByKey, makePane, numberOfPanes } from "./WizardPanes";

/*
 * This react component implements the entire export flow for ELN documents.
 * The dialog is a multi-step wizard that walks the user through the process
 * of exporting their selected documents, dynamically adding steps to request
 * additional metadata as required. In addition to supporting the bundling of
 * the selected documents into one of various different file formats that is
 * then placed in the Gallery, the export dialog also supports exporting to
 * repositories that we integrate with. It is therefore the basis for a lot of
 * the value that RSpace delivers for our users as it is one of the major
 * outflows of their data from our system.
 *
 * Every value the user sets is kept in one TanStack form (see ./exportForm).
 * Each pane is wrapped in a FormGroup over its slice of the values, so that
 * tapping Next validates only the current pane. The export request is built
 * from the form's values when the user taps Export on the last pane.
 */

type ExportDialogArgs = {
  open: boolean;
  onClose?: () => void;
  exportSelection: ExportSelection;
  allowFileStores: boolean;
};

const isArchiveExport = (archiveType: ExportConfig["archiveType"]) => {
  return archiveType === "html" || archiveType === "xml" || archiveType === "eln";
};

function ExportWizard({ open, onClose, exportSelection, allowFileStores }: ExportDialogArgs): React.ReactNode {
  const { t } = useTranslation(["workspace", "common"]);
  const { data: token } = useOauthTokenQuery();
  const { addAlert } = React.useContext(AlertContext);
  const { isViewportSmall } = useViewportDimensions();
  const { trackEvent } = React.useContext(AnalyticsContext);
  const form = useExportForm();
  const confirmFileStoreExport = useFileStoreExportConfirmation(form);
  const [isOpen, setIsOpen] = useState(false);
  const [loading, setLoading] = useState(false);
  const [defaultPageSize, setDefaultPageSize] = useState<PageSize>("A4");
  const [resetPending, setResetPending] = useState(false);
  // counts the tag requests, so that only the latest one's response is kept
  const tagsRequest = useRef(0);

  const { data: raidData } = useRaidIntegrationInfoAjaxQuery();
  const raidEnabled = raidData.success ? raidData.data.enabled : false;

  const exportIds = exportSelection.exportIds ?? [];
  const shouldFetchCommonGroups = exportSelection.type === "selection" && exportIds.length > 0 && Boolean(token);
  const { data: commonGroups = new Map<number, GroupInfo | null>() } = useCommonGroupsShareListingQuery({
    token,
    params: { sharedItemIds: exportIds as string[] },
    enabled: shouldFetchCommonGroups,
  });
  const raidExportStatus = shouldFetchCommonGroups ? getRaidExportEligibility(commonGroups) : null;
  const projectGroupId = raidExportStatus?.isEligible ? raidExportStatus.projectGroup.id : null;

  const [firstPane, setFirstPane] = useState(() => makePane("FormatChoice", t("export.dialog.panes.export")));
  const [activePane, setActivePane] = useState(firstPane);

  const { archiveType, repository, fileStores, repoData } = useStore(form.store, (state) => state.values.exportConfig);

  /*
   * The format and destination switches change which panes are reachable, so
   * the list of panes is rebuilt whenever they change.
   */
  useEffect(() => {
    const newListOfPanes = makePane("FormatChoice", t("export.dialog.panes.export"));
    appendPane(newListOfPanes, makePane("FormatSpecificOptions", t("export.dialog.panes.export")));

    if (repository) {
      if (raidEnabled) {
        appendPane(newListOfPanes, makePane("ExportDialogRaid", t("export.dialog.panes.raid")));
      }
      appendPane(newListOfPanes, makePane("ExportRepo", t("export.dialog.panes.setupRepository")));
    }

    if (fileStores) {
      appendPane(newListOfPanes, makePane("ExportFileStore", t("export.dialog.panes.filestoreExportConfiguration")));
    }

    setFirstPane(newListOfPanes);
    setActivePane(newListOfPanes);
  }, [archiveType, repository, fileStores]);

  useEffect(() => {
    setIsOpen(open);
    form.setFieldValue("exportSelection", exportSelection);
  }, [open, exportSelection]);

  useEffect(() => {
    axios
      .get<{ data: { pageSize: PageSize; defaultPDFConfig: string } }>("/export/ajax/defaultPDFConfig")
      .then((response) => {
        setDefaultPageSize(response.data.data.pageSize);
      })
      .catch((error) => {
        console.log(error);
      });
  }, []);

  /*
   * Resetting the form re-renders the mounted panes straight away, even within
   * a transition, and a later pane cannot render the default values. The reset
   * therefore waits until the first pane has replaced it.
   */
  useEffect(() => {
    if (!resetPending) return;
    form.reset();
    setResetPending(false);
  }, [resetPending]);

  const closeAndReset = () => {
    setIsOpen(false);
    setLoading(false);
    setActivePane(firstPane);
    setResetPending(true);
  };

  const handleClose = () => {
    closeAndReset();
    onClose?.();
  };

  // Called once the current pane's values are valid.
  const goToNextPane = () => {
    const nextPane = activePane.next;
    if (!nextPane) {
      const values = form.state.values;
      let repositoryConfig: RepoDetails | Record<string, never> | null;
      try {
        repositoryConfig = values.exportConfig.repository
          ? buildRepositoryConfig(values.repositoryForm, values.exportConfig.repoData)
          : {};
      } catch (error) {
        console.error(error);
        addAlert(mkAlert({ variant: "error", message: t("common:apiErrors.unknown") }));
        return;
      }
      if (!repositoryConfig) {
        setActivePane(getPaneByKey(firstPane, "ExportRepo"));
        return;
      }
      if (values.exportConfig.repository && values.repositoryForm.tagsStatus === "loading") {
        console.warn("Exporting before the record tags finished loading; sending the tags shown so far");
      }
      submitExport(values, repositoryConfig);
      startTransition(() => {
        handleClose();
      });
    } else {
      startTransition(() => {
        setActivePane(nextPane);
      });
    }
  };

  const handleBack = () => {
    if (activePane.prev) setActivePane(activePane.prev);
  };

  const exportRequest = (values: ExportFormValues, repositoryConfig: RepoDetails | Record<string, never>) => ({
    exportSelection: { ...values.exportSelection },
    exportConfig: { ...values.exportDetails },
    repositoryConfig,
    nfsConfig: { ...values.nfsConfig },
    ...(raidEnabled ? { projectGroupId } : {}),
  });

  const submitExport = (values: ExportFormValues, repositoryConfig: RepoDetails | Record<string, never>) => {
    setLoading(true);

    const url = isArchiveExport(values.exportConfig.archiveType) ? "/export/ajax/exportArchive" : "/export/ajax/export";
    axios
      .post<string>(url, exportRequest(values, repositoryConfig))
      .then((response) => {
        closeAndReset();
        addAlert(
          mkAlert({
            variant: "success",
            message: response.data,
          }),
        );
        trackEvent("user:export:submitted");
      })
      .catch((error) => {
        console.log(error);
        addAlert(
          mkAlert({
            variant: "error",
            message:
              isAxiosError(error) && typeof error.response?.data === "string"
                ? error.response.data
                : t("common:apiErrors.unknown"),
          }),
        );
      });
  };

  /** The record tags of the records that the given values export, or null when they cannot be fetched or read. */
  const fetchTags = async (values: ExportFormValues): Promise<Array<Tag> | null> => {
    setLoading(true);
    try {
      return await fetchExportTags(values.exportConfig.archiveType, exportRequest(values, {}));
    } finally {
      setLoading(false);
    }
  };

  /*
   * Loads the record tags once for the records being exported, and again
   * after a change of format, selection, link depth or versions, or after a
   * failed load. Tags loaded for other records are dropped before the request,
   * so that they cannot be sent with this export. A response is kept only if
   * no later request was made and the answers still describe the same records,
   * so one arriving after the dialog was reset, or repository export was
   * switched off, is discarded.
   */
  const loadTags = async () => {
    const values = form.state.values;
    const requestKey = tagsRequestKey(values);
    const answers = values.repositoryForm;
    if (answers.tagsRequestKey === requestKey && answers.tagsStatus !== "notLoaded") return;
    tagsRequest.current += 1;
    const request = tagsRequest.current;
    form.setFieldValue(
      "repositoryForm",
      (current): RepositoryForm => ({
        ...current,
        // tags the user added after a failed load are kept for the same records
        tags: current.tagsRequestKey === requestKey ? current.tags : [],
        tagsStatus: "loading",
        tagsRequestKey: requestKey,
      }),
    );
    const tags = await fetchTags(values);
    if (request !== tagsRequest.current || form.state.values.repositoryForm.tagsRequestKey !== requestKey) return;
    form.setFieldValue(
      "repositoryForm",
      (current): RepositoryForm =>
        tags === null
          ? { ...current, tagsStatus: "notLoaded" }
          : { ...current, tags: tagsAfterLoad(current.tags, tags), tagsStatus: "loaded" },
    );
  };

  const renderPane = (pane: React.ReactNode, validateAndContinue: () => Promise<void>) => (
    <WizardFrame
      loading={loading}
      steps={numberOfPanes(firstPane)}
      activeStep={getIndexOfPane(firstPane, activePane)}
      isFirstPane={!activePane.prev}
      isLastPane={!activePane.next}
      nextDisabled={archiveType === ""}
      onCancel={handleClose}
      onBack={handleBack}
      onNext={() => {
        void validateAndContinue();
      }}
    >
      {pane}
    </WizardFrame>
  );

  /*
   * Each pane's FormGroup is returned from this one place, so that React keeps
   * the dialog's buttons when the pane changes and only the pane is replaced.
   */
  const renderActivePane = () => {
    switch (activePane.key) {
      case "FormatChoice":
        return (
          <form.FormGroup name="exportConfig" onGroupSubmit={goToNextPane}>
            {(group) =>
              renderPane(
                <FormatChoice form={form} allowFileStores={allowFileStores} defaultPageSize={defaultPageSize} />,
                () => group.handleSubmit(),
              )
            }
          </form.FormGroup>
        );
      case "FormatSpecificOptions":
        return (
          <form.FormGroup
            name="exportDetails"
            validators={{ onSubmit: validateWith(exportDetailsSchema) }}
            onGroupSubmit={goToNextPane}
          >
            {(group) =>
              renderPane(archiveType !== "" && <FormatSpecificOptions form={form} />, () => group.handleSubmit())
            }
          </form.FormGroup>
        );
      case "ExportDialogRaid":
        return (
          <form.FormGroup name="repositoryForm.exportToRaid" onGroupSubmit={goToNextPane}>
            {(group) => renderPane(<ExportDialogRaid form={form} />, () => group.handleSubmit())}
          </form.FormGroup>
        );
      case "ExportRepo":
        return (
          <form.FormGroup
            name="repositoryForm"
            validators={{ onSubmit: repositoryFormValidator(repoData) }}
            onGroupSubmit={goToNextPane}
          >
            {(group) =>
              renderPane(
                <ExportRepo
                  form={form}
                  // the group's errors outlive it, so only those from a Next tapped on this visit are shown
                  errors={group.state.meta.submissionAttempts > 0 ? group.state.meta.errorMap.onSubmit : undefined}
                  loadTags={loadTags}
                />,
                () => group.handleSubmit(),
              )
            }
          </form.FormGroup>
        );
      case "ExportFileStore":
        return (
          <form.FormGroup
            name="fileStoreScan"
            validators={{ onSubmitAsync: () => confirmFileStoreExport() }}
            onGroupSubmit={goToNextPane}
          >
            {(group) => renderPane(<ExportFileStore form={form} />, () => group.handleSubmit())}
          </form.FormGroup>
        );
      default:
        return null;
    }
  };

  return (
    <Dialog open={isOpen} fullWidth={true} maxWidth="sm" onClose={handleClose} fullScreen={isViewportSmall}>
      <DialogTitle data-test-id="modalTitle">{activePane.title}</DialogTitle>
      {renderActivePane()}
    </Dialog>
  );
}

function ExportDialog(props: ExportDialogArgs): React.ReactNode {
  return (
    <StyledEngineProvider injectFirst enableCssLayer>
      <ThemeProvider theme={materialTheme}>
        <Confirm>
          <ExportWizard {...props} />
        </Confirm>
      </ThemeProvider>
    </StyledEngineProvider>
  );
}

export default ExportDialog;
