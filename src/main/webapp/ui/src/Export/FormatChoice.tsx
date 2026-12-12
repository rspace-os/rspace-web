import FormControlLabel from "@mui/material/FormControlLabel";
import Grid from "@mui/material/Grid";
import Radio from "@mui/material/Radio";
import RadioGroup from "@mui/material/RadioGroup";
import Stack from "@mui/material/Stack";
import Switch from "@mui/material/Switch";
import Typography from "@mui/material/Typography";
import { useStore } from "@tanstack/react-form";
import type React from "react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import { OptionExplanation, OptionHeading } from "../components/Inputs/RadioField";
import { useDeploymentProperty } from "../hooks/api/useDeploymentProperty";
import * as FetchingData from "../util/fetchingData";
import { Optional } from "../util/optional";
import * as Parsers from "../util/parsers";
import type { ExportSelection, PageSize } from "./common";
import type { ExportDetails, ExportForm } from "./exportForm";
import { pdfAvailability, wordAvailability } from "./formatAvailability";
import { DEFAULT_REPOSITORY_FORM, NO_REPOSITORY_CHOSEN, type Repo } from "./repositories/common";
import { normaliseRepos, type RepoUiConfig } from "./repositories/normaliseRepos";

export type ArchiveType = "pdf" | "doc" | "xml" | "html" | "eln";

type FormatChoiceArgs = {
  form: ExportForm;
  allowFileStores: boolean;
  // the page size that new PDF and Word options start with
  defaultPageSize: PageSize;
};

/**
 * The options that a newly chosen format starts with.
 */
const initialExportDetails = (
  archiveType: ArchiveType,
  exportName: string,
  pageSize: PageSize,
): NonNullable<ExportDetails> => {
  switch (archiveType) {
    case "html":
    case "eln":
    case "xml":
      return { maxLinkLevel: 1, archiveType, description: "", allVersions: false };
    case "pdf":
      return {
        exportFormat: "PDF",
        exportName,
        provenance: true,
        comments: true,
        annotations: true,
        restartPageNumberPerDoc: true,
        pageSize,
        defaultPageSize: pageSize,
        dateType: "EXP",
        includeFooterAtEndOnly: true,
        setPageSizeAsDefault: false,
        includeFieldLastModifiedDate: true,
        allVersions: false,
      };
    case "doc":
      return {
        exportFormat: "WORD",
        exportName,
        pageSize,
        defaultPageSize: pageSize,
        setPageSizeAsDefault: false,
        allVersions: false,
      };
  }
};

type FormatRadioGroupArgs = {
  archiveType: ArchiveType | "";
  exportSelection: ExportSelection;
  onChange: (event: { target: { value: ArchiveType } }) => void;
};

/**
 * The formats that the selection can be exported in, with those that do not
 * suit the selection disabled.
 */
function FormatRadioGroup({ archiveType, exportSelection, onChange }: FormatRadioGroupArgs): React.ReactNode {
  const { t } = useTranslation(["workspace", "common"]);
  const asposeEnabled = useDeploymentProperty("aspose.enabled");
  // worked out once, when the pane opens, so that the dialog's reset on closing does not change them during its fade
  const [{ pdfAvailable, word }] = useState(() => ({
    pdfAvailable: pdfAvailability(exportSelection),
    word: wordAvailability(exportSelection),
  }));

  return (
    <RadioGroup
      aria-label={t("export.format.chooser.selectLabel")}
      name="exportType"
      value={archiveType}
      // @ts-expect-error TypeScript doesn't realise that the value can only be one of the ArchiveType values
      onChange={onChange}
    >
      <Stack spacing={2}>
        <FormControlLabel
          value="html"
          control={<Radio data-test-id="zip-html" color="primary" />}
          label={
            <>
              <OptionHeading>{t("export.format.chooser.formats.htmlHeading")}</OptionHeading>
              <OptionExplanation>{t("export.format.chooser.formats.htmlExplanation")}</OptionExplanation>
            </>
          }
        />
        <FormControlLabel
          value="xml"
          control={<Radio data-test-id="zip-xml" color="primary" />}
          label={
            <>
              <OptionHeading>{t("export.format.chooser.formats.xmlHeading")}</OptionHeading>
              <OptionExplanation>{t("export.format.chooser.formats.xmlExplanation")}</OptionExplanation>
            </>
          }
        />
        <FormControlLabel
          value="pdf"
          disabled={!pdfAvailable}
          control={<Radio data-test-id="pdf" color="primary" />}
          label={
            <>
              <OptionHeading>{t("export.format.chooser.formats.pdfHeading")}</OptionHeading>
              <OptionExplanation>
                {pdfAvailable
                  ? t("export.format.chooser.formats.pdfAvailable")
                  : t("export.format.chooser.formats.pdfUnavailable")}
              </OptionExplanation>
            </>
          }
        />
        <FormControlLabel
          value="eln"
          control={<Radio data-test-id="zip-eln" color="primary" />}
          label={
            <>
              <OptionHeading>{t("export.format.chooser.formats.elnHeading")}</OptionHeading>
              <OptionExplanation>{t("export.format.chooser.formats.elnExplanation")}</OptionExplanation>
            </>
          }
        />
        {FetchingData.getSuccessValue(asposeEnabled).flatMap(Parsers.isBoolean).orElse(false) && (
          <FormControlLabel
            value="doc"
            disabled={!word.available}
            control={<Radio data-test-id="doc" color="primary" />}
            label={
              <>
                <OptionHeading>{t("export.format.chooser.formats.docHeading")}</OptionHeading>
                <OptionExplanation>
                  {word.available ? t("export.format.chooser.formats.docAvailable") : t(word.messageKey)}
                </OptionExplanation>
              </>
            }
          />
        )}
      </Stack>
    </RadioGroup>
  );
}

/*
 * The list is fetched again on each visit to the format pane, so the chosen
 * repository is found again by identity. Nothing is chosen when it is gone,
 * so the user must choose again.
 */
const repoChoiceIn = (repoData: ReadonlyArray<Repo>, previous: ReadonlyArray<Repo>, repoChoice: number): number => {
  const chosen = previous[repoChoice];
  if (!chosen) return repoChoice === NO_REPOSITORY_CHOSEN ? NO_REPOSITORY_CHOSEN : 0;
  const index = repoData.findIndex(
    (repo) => repo.repoName === chosen.repoName && String(repo.repoCfg) === String(chosen.repoCfg),
  );
  return index === -1 ? NO_REPOSITORY_CHOSEN : index;
};

function FormatChoice({ form, allowFileStores, defaultPageSize }: FormatChoiceArgs): React.ReactNode {
  const { t } = useTranslation(["workspace", "common"]);
  const [msgBlockingRepoChoice, setMsgBlockingRepoChoice] = useState<Optional<string>>(
    Optional.present(t("common:loading")),
  );
  const exportSelection = useStore(form.store, (state) => state.values.exportSelection);
  const {
    archiveType,
    repository: repoSelected,
    fileStores: fileStoresSelected,
    allVersions,
  } = useStore(form.store, (state) => state.values.exportConfig);

  const repoCheck = () => {
    const url = "/repository/ajax/repo/uiConfig";

    axios
      .get<Array<RepoUiConfig> | { exceptionMessage: string }>(url)
      .then((response) => {
        const repos = response.data;
        if (!Array.isArray(repos)) throw new Error(repos.exceptionMessage);
        if (repos.length === 0) {
          setMsgBlockingRepoChoice(Optional.present(t("export.format.chooser.noRepoSetup")));
          return;
        }
        setMsgBlockingRepoChoice(Optional.empty());

        const repoData = normaliseRepos(repos);
        const { exportConfig, repositoryForm } = form.state.values;
        form.setFieldValue(
          "repositoryForm.repoChoice",
          repoChoiceIn(repoData, exportConfig.repoData, repositoryForm.repoChoice),
        );
        form.setFieldValue("exportConfig.repoData", repoData);
      })
      .catch(() => {
        setMsgBlockingRepoChoice(Optional.present(t("export.format.chooser.repoFetchError")));
      });
  };

  useEffect(() => {
    repoCheck();
  }, []);

  // PDF and Word exports are named after the selection
  const defaultExportName = () => {
    if (exportSelection.type === "selection" && exportSelection.exportNames.length > 0)
      return exportSelection.exportNames[0].trimStart();
    if (exportSelection.type === "user")
      return t("export.dialog.defaultExportName.userAllWork", { username: exportSelection.username });
    if (exportSelection.type === "group")
      return t("export.dialog.defaultExportName.groupAllWork", { groupName: exportSelection.groupName });
    return t("export.dialog.defaultExportName.exportData");
  };

  const setAllVersions = (checked: boolean) => {
    form.setFieldValue("exportConfig.allVersions", checked);
    form.setFieldValue("exportDetails", (details) => details && { ...details, allVersions: checked });
  };

  const handleChange = ({ target: { value } }: { target: { value: ArchiveType } }) => {
    form.setFieldValue("exportConfig.archiveType", value);
    form.setFieldValue("exportDetails", initialExportDetails(value, defaultExportName(), defaultPageSize));
    if (value === "pdf" || value === "doc") form.setFieldValue("exportConfig.fileStores", false);
    if (value !== "xml") setAllVersions(false);
  };

  return (
    <Grid container>
      <h3>{t("export.format.chooser.heading")}</h3>
      <FormatRadioGroup archiveType={archiveType} exportSelection={exportSelection} onChange={handleChange} />
      <Typography variant="h6" component="h3" sx={{ marginTop: "20px" }}>
        {t("export.format.chooser.additionalDestinations")}
      </Typography>
      <Grid size={12}>
        <FormControlLabel
          control={
            <Switch
              checked={repoSelected}
              onChange={({ target: { checked } }) => {
                form.setFieldValue("exportConfig.repository", checked);
                form.setFieldValue("repositoryForm", DEFAULT_REPOSITORY_FORM);
              }}
              value="repository"
              color="primary"
              disabled={msgBlockingRepoChoice.isPresent()}
              data-test-id="repo"
              slotProps={{ input: { role: "checkbox" } }}
            />
          }
          label={msgBlockingRepoChoice.orElse(t("export.format.chooser.exportToRepository"))}
        />
      </Grid>
      {allowFileStores && (archiveType === "html" || archiveType === "xml" || archiveType === "eln") && (
        <Grid size={12}>
          <h3>{t("export.format.chooser.filestoresSection")}</h3>
          <FormControlLabel
            control={
              <Switch
                checked={fileStoresSelected}
                onChange={({ target: { checked } }) => {
                  form.setFieldValue("exportConfig.fileStores", checked);
                  form.setFieldValue("nfsConfig.includeNfsFiles", checked);
                }}
                value="fileStores"
                color="primary"
                data-test-id="filestores"
                slotProps={{ input: { role: "checkbox" } }}
              />
            }
            label={t("export.format.chooser.includeFilestoreLinks")}
          />
        </Grid>
      )}
      {(archiveType === "xml" || archiveType === "eln") && (
        <Grid size={12}>
          <h3>{t("export.format.chooser.revisionsSection")}</h3>
          <FormControlLabel
            control={
              <Switch
                checked={allVersions}
                onChange={({ target: { checked } }) => setAllVersions(checked)}
                value="allVersions"
                color="primary"
                data-test-id="allVersions"
                slotProps={{ input: { role: "checkbox" } }}
              />
            }
            label={t("export.format.chooser.includeAllVersions")}
          />
        </Grid>
      )}
    </Grid>
  );
}

export default FormatChoice;
