import FormControlLabel from "@mui/material/FormControlLabel";
import Grid from "@mui/material/Grid";
import Radio from "@mui/material/Radio";
import RadioGroup from "@mui/material/RadioGroup";
import Stack from "@mui/material/Stack";
import Switch from "@mui/material/Switch";
import Typography from "@mui/material/Typography";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import { OptionExplanation, OptionHeading } from "../components/Inputs/RadioField";
import { useDeploymentProperty } from "../hooks/api/useDeploymentProperty";
import * as FetchingData from "../util/fetchingData";
import { Optional } from "../util/optional";
import * as Parsers from "../util/parsers";
import type { Validator } from "../util/Validator";
import type { ExportSelection } from "./common";
import { pdfAvailability, wordAvailability } from "./formatAvailability";
import type { Repo } from "./repositories/common";
import { normaliseRepos, type RepoUiConfig } from "./repositories/normaliseRepos";

export type ArchiveType = "pdf" | "doc" | "xml" | "html" | "eln";

type FormatChoiceArgs = {
  exportConfigUpdate: {
    (key: "repoData", repos: ReadonlyArray<Repo>): void;
    (key: "archiveType", archiveType: ArchiveType): void;
    (key: "fileStores", includeFilesInFilestores: boolean): void;
    (key: "allVersions", allVersions: boolean): void;
    (key: "repository", exportToRepository: boolean): void;
  };
  exportSelection: ExportSelection;
  validator: Validator;
  archiveType: ArchiveType | "";
  allowFileStores: boolean;
  repoSelected: boolean;
  allVersions: boolean;
  fileStoresSelected: boolean;
  updateFileStores: (key: "includeNfsFiles", incluedNfsFiles: boolean) => void;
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

function FormatChoice({
  exportConfigUpdate,
  exportSelection,
  validator,
  archiveType,
  allowFileStores,
  repoSelected,
  allVersions,
  fileStoresSelected,
  updateFileStores,
}: FormatChoiceArgs): React.ReactNode {
  const { t } = useTranslation(["workspace", "common"]);
  const [msgBlockingRepoChoice, setMsgBlockingRepoChoice] = useState<Optional<string>>(
    Optional.present(t("common:loading")),
  );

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

        exportConfigUpdate("repoData", normaliseRepos(repos));
      })
      .catch(() => {
        setMsgBlockingRepoChoice(Optional.present(t("export.format.chooser.repoFetchError")));
      });
  };

  useEffect(() => {
    repoCheck();
  }, []);

  useEffect(() => {
    validator.setValidFunc(() => Promise.resolve(true));
  }, [validator]);

  const handleChange = ({ target: { value } }: { target: { value: ArchiveType } }) => {
    exportConfigUpdate("archiveType", value);
    if (value === "pdf" || value === "doc") exportConfigUpdate("fileStores", false);
    if (value !== "xml") exportConfigUpdate("allVersions", false);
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
              onChange={({ target: { checked } }) => exportConfigUpdate("repository", checked)}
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
                  exportConfigUpdate("fileStores", checked);
                  updateFileStores("includeNfsFiles", checked);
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
                onChange={({ target: { checked } }) => {
                  exportConfigUpdate("allVersions", checked);
                }}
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

export default observer(FormatChoice);
