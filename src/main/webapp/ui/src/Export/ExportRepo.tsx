import Alert from "@mui/material/Alert";
import type { AutocompleteInputChangeReason } from "@mui/material/Autocomplete";
import Collapse from "@mui/material/Collapse";
import Divider from "@mui/material/Divider";
import FormControl from "@mui/material/FormControl";
import FormControlLabel from "@mui/material/FormControlLabel";
import FormLabel from "@mui/material/FormLabel";
import Grid from "@mui/material/Grid";
import Radio from "@mui/material/Radio";
import RadioGroup from "@mui/material/RadioGroup";
import Switch from "@mui/material/Switch";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useEffect, useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import type { DMPUserInternalId } from "@/eln-dmp-integration/linkedPlan";
import DMPTableSmall from "../eln-dmp-integration/DMPTool/DMPTableSmall";
import { mapNullable } from "../util/Util";
import type { Validator } from "../util/Validator";
import { chosenLicense, chosenSubject, listedPlans, plansToSend } from "./repositories/buildRepositoryConfig";
import { type Person, REPOS_WITHOUT_PEOPLE_OR_SUBJECT, type Repo, type RepositoryForm } from "./repositories/common";
import DataverseRepo from "./repositories/DataverseRepo";
import DigitalCommonsDataRepo from "./repositories/DigitalCommonsDataRepo";
import DryadRepo from "./repositories/DryadRepo";
import FigshareRepo from "./repositories/FigshareRepo";
import type { Tag } from "./repositories/Tags";
import ZenodoRepo from "./repositories/ZenodoRepo";

type RepositoryFormField = "repoChoice" | "title" | "description" | "subject" | "license" | "publish";

const STANDARD_VALIDATIONS = {
  description: false,
  title: false,
  author: false,
  contact: false,
  subject: false,
};

const DRYAD_VALIDATIONS = {
  ...STANDARD_VALIDATIONS,
  crossrefFunder: false,
};

type ExportRepoArgs = {
  validator: Validator;
  repoList: Array<Repo>;
  form: RepositoryForm;
  onFormChange: (changes: Partial<RepositoryForm>) => void;
  loadTags: () => Promise<void>;
};

const DmpSelector = observer(
  ({
    form,
    onFormChange,
    repo,
  }: {
    form: RepositoryForm;
    onFormChange: (changes: Partial<RepositoryForm>) => void;
    repo: Repo;
  }) => {
    const { t } = useTranslation("workspace");
    const addSelectedPlan = (id: DMPUserInternalId) => {
      if (!form.selectedPlans.includes(id)) onFormChange({ selectedPlans: [...form.selectedPlans, id] });
    };

    const removeSelectedPlan = (id: DMPUserInternalId) => {
      onFormChange({ selectedPlans: form.selectedPlans.filter((planId) => planId !== id) });
    };

    return mapNullable(
      (dmps) => (
        <Grid container sx={{ width: "100%" }}>
          <Grid size={12}>
            <FormControlLabel
              control={
                <Switch
                  checked={form.linkDMP}
                  onChange={({ target: { checked } }) => onFormChange({ linkDMP: checked })}
                  value="link DMP"
                  color="primary"
                  data-test-id="link DMP"
                  slotProps={{ input: { role: "checkbox" } }}
                />
              }
              label={t("export.repositories.dmp.associateLabel")}
            />
          </Grid>
          <Grid size={12}>
            <Collapse in={form.linkDMP} component="div" collapsedSize={0}>
              <DMPTableSmall
                plans={dmps}
                selectedPlans={form.selectedPlans}
                addSelectedPlan={addSelectedPlan}
                removeSelectedPlan={removeSelectedPlan}
              />
              {repo.repoName === "app.zenodo" && listedPlans(form.selectedPlans, dmps).length > 1 && (
                <Alert severity="error">{t("export.repositories.dmp.zenodoLimit")}</Alert>
              )}
            </Collapse>
          </Grid>
        </Grid>
      ),
      repo.linkedDMPs,
    );
  },
);

const parseFunder = (funder: string | undefined): { name: string } | null => {
  if (!funder) return null;
  try {
    return JSON.parse(funder) as { name: string };
  } catch (e) {
    console.warn("Ignoring an unreadable Dryad funder", e);
    return null;
  }
};

function ExportRepo({ validator, repoList, form, onFormChange, loadTags }: ExportRepoArgs): React.ReactNode {
  const { t } = useTranslation("workspace");
  const [inputValidations, setInputValidations] = useState<typeof STANDARD_VALIDATIONS | typeof DRYAD_VALIDATIONS>(
    STANDARD_VALIDATIONS,
  );
  const [submitAttempt, setSubmitAttempt] = useState(false);
  const [crossrefFunders, setCrossrefFunders] = useState<Array<{ name: string }>>([]);
  // a new object on every render would make the funder field discard what the user is typing
  const funder = useMemo(() => parseFunder(form.otherProperties.funder), [form.otherProperties.funder]);

  useEffect(() => {
    void loadTags();
  }, []);

  useEffect(() => {
    validator.setValidFunc(() => {
      const repo: Repo | undefined = repoList[form.repoChoice];
      if (!repo) return Promise.resolve(false);
      let validations: Record<string, boolean> = { ...STANDARD_VALIDATIONS };

      if (repo.repoName === "app.dryad") {
        validations = { ...DRYAD_VALIDATIONS };
        if (form.otherProperties.funder) validations.crossrefFunder = true;
      }

      const needsPeopleAndSubject = !REPOS_WITHOUT_PEOPLE_OR_SUBJECT.has(repo.repoName);
      if (form.description.length > 2) validations.description = true;
      if (!needsPeopleAndSubject || chosenSubject(form, repo) !== "") validations.subject = true;
      if (form.title.length > 2) validations.title = true;
      if (!needsPeopleAndSubject || form.authors.length) validations.author = true;
      if (!needsPeopleAndSubject || form.contacts.length) validations.contact = true;

      setInputValidations(validations as typeof STANDARD_VALIDATIONS | typeof DRYAD_VALIDATIONS);
      setSubmitAttempt(true);

      return Promise.resolve(
        [...Object.values(validations), !(repo.repoName === "app.zenodo" && plansToSend(form, repo).length > 1)].every(
          (b) => b,
        ),
      );
    });
  }, [validator, repoList, form]);

  // Only these names are accepted, so a repository form that sends any other field fails to type-check
  const handleChange = ({ target: { name, value } }: { target: { name: RepositoryFormField; value: string } }) => {
    switch (name) {
      case "repoChoice":
        onFormChange({ repoChoice: Number(value) });
        return;
      case "license":
        onFormChange({
          licenseName: repoList[form.repoChoice].license.licenses[Number(value)].licenseDefinition.name,
        });
        return;
      case "publish":
        onFormChange({ publish: value === "true" });
        return;
      case "title":
      case "description":
      case "subject":
        onFormChange({ [name]: value });
        return;
      default: {
        const unhandled: never = name;
        throw new Error(`Unhandled Repository step field: ${String(unhandled)}`);
      }
    }
  };

  const handleMetadataLanguageChange = (event: { target: { value: string } }) => {
    onFormChange({ otherProperties: { ...form.otherProperties, metadataLanguage: event.target.value } });
  };

  const updatePeople = (people: Array<Person>) => {
    onFormChange({
      authors: people.filter((person) => person.type === "Author"),
      contacts: people.filter((person) => person.type === "Contact"),
    });
  };

  const handleCrossrefFunderChange = (_: unknown, funder: { name: string } | null) => {
    const otherProperties = { ...form.otherProperties };
    if (funder) otherProperties.funder = JSON.stringify(funder);
    else delete otherProperties.funder;
    onFormChange({ otherProperties });
  };

  const onTagsChange = ({ target: { value } }: { target: { value: Array<Tag> } }) => {
    onFormChange({ tags: value });
  };

  const fetchCrossrefFunders = async (query: string) => {
    try {
      const searchParams = new URLSearchParams();
      if (query) {
        searchParams.append("query", query);
      }
      const { data } = await axios.get<{
        message: { items: Array<{ name: string }> };
      }>("https://api.crossref.org/funders", {
        params: searchParams,
      });
      setCrossrefFunders(data.message.items);
    } catch (error) {
      console.error("Error retrieving funders from crossref API:", error);
    }
  };

  const handleFetchCrossrefFunder = (
    _event: React.SyntheticEvent<Element, Event>,
    searchTerm: string,
    reason: AutocompleteInputChangeReason,
  ) => {
    if (searchTerm && searchTerm.length > 2 && reason === "input") {
      void fetchCrossrefFunders(searchTerm);
    }
  };

  // nothing is chosen when the chosen repository left the list
  const repo: Repo | undefined = repoList[form.repoChoice];
  const license = repo ? chosenLicense(form, repo) : undefined;
  const licenseIndex = repo && license ? repo.license.licenses.indexOf(license) : 0;
  const fetchingTags = form.tagsStatus === "loading";

  return (
    <Grid container sx={{ flexDirection: "column", width: "100%" }} spacing={1}>
      <Grid size={12}>
        <FormControl component="fieldset">
          <FormLabel component="legend">{t("export.repositories.choiceLabel")}</FormLabel>
          <RadioGroup
            aria-label={t("export.repositories.labels.choice")}
            name="repoChoice"
            value={form.repoChoice.toString()}
            onChange={({ target: { value } }) => handleChange({ target: { name: "repoChoice", value } })}
          >
            {repoList.map((r, i) => (
              <div key={r.repoName}>
                <FormControlLabel
                  value={`${i}`}
                  control={
                    <Radio
                      color="primary"
                      slotProps={{
                        input: {
                          "data-testid": `radio-button-${r.repoName}`,
                        } as Record<string, unknown>,
                      }}
                    />
                  }
                  label={r.displayName + (r.label ? ` - ${r.label}` : "")}
                  data-testid={`repo-label-${r.repoName}`}
                />
              </div>
            ))}
          </RadioGroup>
        </FormControl>
      </Grid>
      <Grid>
        <Divider orientation="horizontal" />
      </Grid>
      <Grid>
        {repo?.repoName === "app.dryad" && (
          <>
            <DmpSelector form={form} onFormChange={onFormChange} repo={repo} />
            <DryadRepo
              repo={repo}
              handleChange={handleChange}
              updatePeople={updatePeople}
              handleCrossrefFunderChange={handleCrossrefFunderChange}
              handleFetchCrossrefFunder={handleFetchCrossrefFunder}
              crossrefFunders={crossrefFunders}
              funder={funder}
              inputValidations={inputValidations as typeof DRYAD_VALIDATIONS}
              submitAttempt={submitAttempt}
              contacts={form.contacts}
              authors={form.authors}
              title={form.title}
              description={form.description}
              subject={chosenSubject(form, repo)}
              license={licenseIndex}
            />
          </>
        )}
        {repo?.repoName === "app.dataverse" && (
          <>
            <DmpSelector form={form} onFormChange={onFormChange} repo={repo} />
            <DataverseRepo
              repo={repo}
              handleChange={handleChange}
              updatePeople={updatePeople}
              inputValidations={inputValidations}
              submitAttempt={submitAttempt}
              contacts={form.contacts}
              authors={form.authors}
              title={form.title}
              description={form.description}
              license={licenseIndex}
              subject={chosenSubject(form, repo)}
              onTagsChange={onTagsChange}
              tags={form.tags}
              fetchingTags={fetchingTags}
              metadataLanguage={form.otherProperties.metadataLanguage ?? ""}
              handleMetadataLanguageChange={handleMetadataLanguageChange}
            />
          </>
        )}
        {repo?.repoName === "app.figshare" && (
          <>
            <DmpSelector form={form} onFormChange={onFormChange} repo={repo} />
            <FigshareRepo
              repo={repo}
              handleChange={handleChange}
              updatePeople={updatePeople}
              inputValidations={inputValidations}
              submitAttempt={submitAttempt}
              contacts={form.contacts}
              authors={form.authors}
              title={form.title}
              description={form.description}
              license={licenseIndex}
              publish={form.publish}
              subject={chosenSubject(form, repo)}
            />
          </>
        )}
        {repo?.repoName === "app.zenodo" && (
          <>
            <DmpSelector form={form} onFormChange={onFormChange} repo={repo} />
            <ZenodoRepo
              handleChange={handleChange}
              inputValidations={inputValidations}
              submitAttempt={submitAttempt}
              title={form.title}
              description={form.description}
              tags={form.tags}
              fetchingTags={fetchingTags}
              onTagsChange={onTagsChange}
            />
          </>
        )}
        {repo?.repoName === "app.digitalCommonsData" && (
          <>
            <DmpSelector form={form} onFormChange={onFormChange} repo={repo} />
            <DigitalCommonsDataRepo
              handleChange={handleChange}
              inputValidations={inputValidations}
              submitAttempt={submitAttempt}
              title={form.title}
              description={form.description}
              tags={form.tags}
              fetchingTags={fetchingTags}
              onTagsChange={() => {}}
            />
          </>
        )}
      </Grid>
    </Grid>
  );
}

export default observer(ExportRepo);
