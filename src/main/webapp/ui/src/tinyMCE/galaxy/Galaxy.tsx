import CircularProgress from "@mui/material/CircularProgress";
import CssBaseline from "@mui/material/CssBaseline";
import FormControlLabel from "@mui/material/FormControlLabel";
import Grid from "@mui/material/Grid";
import Modal from "@mui/material/Modal";
import Radio from "@mui/material/Radio";
import RadioGroup from "@mui/material/RadioGroup";
import Stack from "@mui/material/Stack";
import { ThemeProvider } from "@mui/material/styles";
import StyledEngineProvider from "@mui/styled-engine/StyledEngineProvider";
import { createRowSelectionManager, DataGrid, type GridRowId, type GridRowSelectionModel } from "@mui/x-data-grid";
import DOMPurify from "dompurify";
import React, { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import { HeadingContext } from "@/components/DynamicHeadingLevel";
import TitledBox from "@/components/TitledBox";
import { ErrorReason } from "@/eln/eln-external-workflows/Enums";
import ErrorView from "@/eln/eln-external-workflows/ErrorView";
import { WorkFlowIcon } from "@/eln/eln-external-workflows/ExternalWorkflowInvocations";
import TransRichText from "@/modules/common/i18n/TransRichText";
import materialTheme from "@/theme";
import { DataGridColumn } from "@/util/table";
import useLocalStorage from "../../hooks/browser/useLocalStorage";

export type AttachedRecords = {
  id: string;
  html: HTMLElement;
};
export type GalaxyArgs = {
  fieldId: string | undefined;
  recordId: string;
  attachedFileInfo: AttachedRecords[];
};
export type RSpaceErrorResponse = {
  status?: number;
  data?: { exceptionMessage?: string; errorId?: string };
};
// a network failure has no response
export type RSpaceError = { message: string; response?: RSpaceErrorResponse };

function Galaxy({ fieldId, recordId, attachedFileInfo }: GalaxyArgs) {
  const { t } = useTranslation("workspace");
  // subscribes to the TinyMCE editor, an external event source, once per dialog
  useEffect(() => {
    const editor = parent.tinymce.activeEditor;
    const onGalaxyUsed = () => {
      setDoUpload(true);
      // lets the document page show the field's Galaxy workflows
      parent.dispatchEvent(new CustomEvent("galaxy-used", { detail: { fieldId: editor?.id } }));
    };
    const stopListening = () => editor?.off("galaxy-used", onGalaxyUsed);
    editor?.on("galaxy-used", onGalaxyUsed);
    // TinyMCE closes the dialog by removing its iframe, which does not unmount this component
    window.addEventListener("pagehide", stopListening);
    return () => {
      stopListening();
      window.removeEventListener("pagehide", stopListening);
    };
  }, []);

  const sendDataToGalaxy = async () => {
    setHistoryId(null);
    setUploading(true);
    window.parent.postMessage(
      {
        mceAction: "uploading",
      },
      "*",
    );
    try {
      const createdGalaxyHistoryHistory = (await setUpGalaxyData()).data;
      const historyId = createdGalaxyHistoryHistory.id;
      setHistoryId(historyId);
      setHistoryName(createdGalaxyHistoryHistory.name);
    } catch (error) {
      handleRequestError(error as RSpaceError);
    } finally {
      handleUploadComplete();
    }

    function handleUploadComplete() {
      setUploading(false);
      window.parent.postMessage(
        {
          mceAction: "uploading-complete",
        },
        "*",
      );
      window.parent.postMessage(
        {
          mceAction: "enableClose",
        },
        "*",
      );
    }
  };
  const defaultServerAlias = "galaxy eu server";
  /**
   * Set default to EU as this is the domain of most RSpace users?
   **/
  const [targetAlias, setTargetAlias] = useLocalStorage("galaxyServerChoice", defaultServerAlias);
  type GalaxyServer = { GALAXY_ALIAS: string; GALAXY_URL: string };
  const [servers, setServers] = React.useState<Array<GalaxyServer>>([]);
  const [attachedFiles, setAttachedFiles] = useState<Array<AttachedRecords>>([]);
  const [selectedAttachmentIds, setSelectedAttachmentIds] = useState<GridRowSelectionModel>({
    type: "include",
    ids: new Set<GridRowId>([]),
  });
  const [historyId, setHistoryId] = useState(null);
  const [historyName, setHistoryName] = useState(null);
  const [uploading, setUploading] = useState(false);
  const [doUpload, setDoUpload] = useState(false);
  const [errorReason, setErrorReason] = useState<(typeof ErrorReason)[keyof typeof ErrorReason]>(ErrorReason.None);
  const [errorMessage, setErrorMessage] = useState("");
  useEffect(() => {
    void setAttachedFiles(attachedFileInfo);
  }, []);
  useEffect(() => {
    async function getGalaxyIntegrationInfo() {
      try {
        const galaxyIntegrationInfo = (
          await axios.get("/integration/integrationInfo", {
            params: new URLSearchParams({ name: "GALAXY" }),
            responseType: "json",
          })
        ).data;
        const authenticatedServers = Object.entries(galaxyIntegrationInfo.data.options)
          .filter(([k]) => k !== "GALAXY_CONFIGURED_SERVERS")
          .flatMap((auth) => auth[1] as GalaxyServer);
        setServers(authenticatedServers);
        if (!authenticatedServers || authenticatedServers.length === 0) {
          throw new Error(
            "You must configure at least one Galaxy server to use this feature. Please go to the Galaxy integration settings to do this. " +
              " If you have configured a Galaxy server, please check with your Sysadmin that your server is listed in RSpace Properties under the key 'galaxy.configured.servers' as an 'alias' and 'url'.",
          );
        }
        //could happen if properties for galaxy are changed and dont match any value in local storage or the default value given for localstorage of 'eu server'
        if (!authenticatedServers.some((server) => server.GALAXY_ALIAS === targetAlias)) {
          setTargetAlias(authenticatedServers[0].GALAXY_ALIAS);
        }
      } catch (error) {
        setErrorMessage((error as RSpaceError).message);
        console.error("Failed to fetch servers", error);
      }
    }

    getGalaxyIntegrationInfo();
  }, []);
  const handleDataTypeChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const datatype = e.target.value;
    setTargetAlias(datatype);
  };

  const getGalaxyUrl = (): string => {
    const targetServer = servers.find((server) => targetAlias === server.GALAXY_ALIAS);
    return targetServer ? targetServer.GALAXY_URL : "";
  };

  // "Select all" gives an exclude model, so resolve the selection against the rows
  const getSelectedAttachmentIds = (): Array<GridRowId> => {
    const selection = createRowSelectionManager(selectedAttachmentIds);
    return attachedFiles.map(({ id }) => id).filter((id) => selection.has(id));
  };

  const setUpGalaxyData = async () => {
    const selectedIds = getSelectedAttachmentIds();
    return axios.post("/apps/galaxy/setUpDataInGalaxyFor", null, {
      params: {
        targetAlias,
        recordId,
        fieldId,
        selectedAttachmentIds: selectedIds.join(","),
      },
    });
  };
  /**
   * If tinymce event calls upload code directly, blocking modal does not wait for full upload before it closes.
   * Having tinymce event set a react state which then triggers the upload code resolves this issue.
   */
  useEffect(() => {
    async function doTheUpload() {
      if (doUpload) {
        await sendDataToGalaxy();
        window.parent.postMessage(
          {
            mceAction: "no-data-selected",
          },
          "*",
        );
      }
    }

    doTheUpload();
  }, [doUpload]);
  useEffect(() => {
    const selectedIds = getSelectedAttachmentIds();
    window.parent.postMessage(
      {
        mceAction: selectedIds.length === 0 || servers.length === 0 ? "no-data-selected" : "data-selected",
      },
      "*",
    );
    void setAttachedFiles(attachedFileInfo);
  }, [selectedAttachmentIds]);

  function handleRequestError(error: RSpaceError) {
    // error.message is generated by axios and contains user unfriendly response codes, therefore only use as a last resort
    const data = error.response?.data;
    let responseError = data?.exceptionMessage || error.message;
    responseError += data?.errorId ? ` (errorId: ${data.errorId})` : "";
    setErrorMessage(responseError);
    switch (error.response?.status) {
      case 408:
        setErrorReason(ErrorReason.Timeout);
        break;
      case 404:
        setErrorReason(ErrorReason.NotFound);
        break;
      case 403:
        setErrorReason(ErrorReason.Unauthorized);
        break;
      case 400:
        setErrorReason(ErrorReason.BadRequest);
        break;
      default:
        setErrorReason(ErrorReason.UNKNOWN);
    }
  }

  return (
    <StyledEngineProvider injectFirst enableCssLayer>
      {/* base typography, own copy of the rules this page needs from styles/simplicity/typo.css (RSDEV-1227) */}
      <style>{`
        body { text-align: left; font-family: arial, sans-serif; font-size: 76%; color: #444; }
        a, a:link, a:active { text-decoration: none; }
      `}</style>
      <link rel="stylesheet" href="/styles/simplicity/typoEdit.css" />
      <CssBaseline />
      <ThemeProvider theme={materialTheme}>
        <HeadingContext level={3}>
          {historyId && (
            <TitledBox title={t("tinymce.galaxy.viewWorkflowTitle")} border>
              <Stack spacing={2} sx={{ alignItems: "flex-start" }}>
                <p>{t("tinymce.galaxy.historyViewedHere")} </p>
                <p>
                  <a
                    href={`${getGalaxyUrl()}/histories/view?id=${historyId}`}
                    target="galaxyWithHistory"
                    rel="noreferrer noopener"
                  >
                    {historyName}
                  </a>{" "}
                  {t("tinymce.galaxy.opensInNewTab")}{" "}
                </p>
                <p>
                  <strong> {t("tinymce.galaxy.annotationMetadata")}</strong>
                </p>
                <p>
                  <strong> {t("tinymce.galaxy.workflowIconNote")}</strong>
                </p>
              </Stack>
            </TitledBox>
          )}
          {!historyId && (
            <>
              <TitledBox title={t("tinymce.galaxy.chooseDataTitle")} border>
                <Stack spacing={2} sx={{ alignItems: "flex-start" }}>
                  {servers && (
                    <>
                      <label htmlFor="serverChoice">{t("tinymce.galaxy.chooseGalaxyServer")}</label>
                      <RadioGroup
                        id="serverChoice"
                        row
                        aria-label={t("tinymce.galaxy.chooseGalaxyServer")}
                        name={t("tinymce.galaxy.chooseGalaxyServer")}
                        defaultValue={targetAlias}
                        value={targetAlias}
                        onChange={handleDataTypeChange}
                      >
                        {servers.map((server) => (
                          <FormControlLabel
                            key={server.GALAXY_ALIAS}
                            value={server.GALAXY_ALIAS}
                            control={<Radio color="primary" />}
                            label={server.GALAXY_ALIAS}
                            checked={server.GALAXY_ALIAS === targetAlias}
                          />
                        ))}
                      </RadioGroup>
                    </>
                  )}
                  <p>{t("tinymce.galaxy.chooseAttachedFiles")}</p>
                  <TransRichText
                    i18nKey="workspace:tinymce.galaxy.allSelectedFilesCombined"
                    values={{ format: t("tinymce.galaxy.datasetNameFormat") }}
                  />
                  <p>{t("tinymce.galaxy.uploadToGalaxyNote")}</p>
                  <p>
                    <strong>{t("tinymce.galaxy.rspaceWillStoreDetails")}</strong>
                  </p>
                  {errorMessage && (
                    <ErrorView errorReason={errorReason} errorMessage={errorMessage} WorkFlowIcon={WorkFlowIcon} />
                  )}
                  <Modal
                    open={uploading}
                    aria-label={t("tinymce.galaxy.uploadInProgressLabel")}
                    title={t("tinymce.galaxy.uploadInProgressTitle")}
                  >
                    <Grid
                      container
                      spacing={0}
                      sx={{
                        alignItems: "center",
                        justifyContent: "center",
                        flexDirection: "column",
                        minHeight: "100vh",
                      }}
                    >
                      <Grid size={3}>
                        {uploading && <CircularProgress variant="indeterminate" value={1} size="8rem" />}
                      </Grid>
                    </Grid>
                  </Modal>
                </Stack>
              </TitledBox>
              <DataGrid
                onRowSelectionModelChange={(newRowSelectionModel: GridRowSelectionModel) => {
                  setSelectedAttachmentIds(newRowSelectionModel);
                }}
                rowSelectionModel={selectedAttachmentIds}
                getRowHeight={() => "auto"}
                rows={attachedFiles}
                disableColumnSelector={true}
                columns={[
                  DataGridColumn.newColumnWithFieldName<"html", AttachedRecords>("html", {
                    maxWidth: 370,
                    headerName: t("tinymce.galaxy.columns.file"),
                    flex: 1,
                    sortable: false,
                    renderCell: ({ row }) => (
                      <div
                        dangerouslySetInnerHTML={{
                          __html: DOMPurify.sanitize(row.html),
                        }}
                      />
                    ),
                  }),
                ]}
                loading={false}
                checkboxSelection
                getRowId={(row) => row.id}
                initialState={{
                  columns: {},
                }}
                density="compact"
                disableColumnFilter
                hideFooter
                autoHeight
                localeText={{
                  noRowsLabel: "No Data is attached to this document",
                }}
              />
            </>
          )}
        </HeadingContext>
      </ThemeProvider>
    </StyledEngineProvider>
  );
}

export default Galaxy;
