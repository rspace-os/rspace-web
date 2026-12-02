import Collapse from "@mui/material/Collapse";
import Divider from "@mui/material/Divider";
import FormControl from "@mui/material/FormControl";
import FormControlLabel from "@mui/material/FormControlLabel";
import FormLabel from "@mui/material/FormLabel";
import Grid from "@mui/material/Grid";
import Radio from "@mui/material/Radio";
import RadioGroup from "@mui/material/RadioGroup";
import Switch from "@mui/material/Switch";
import { useStore } from "@tanstack/react-form";
import type React from "react";
import { useEffect, useMemo } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import type { DMPUserInternalId } from "@/eln-dmp-integration/linkedPlan";
import DMPTableSmall from "../eln-dmp-integration/DMPTool/DMPTableSmall";
import { mapNullable } from "../util/Util";
import { type ExportForm, validateWith } from "./exportForm";
import { chosenLicense, chosenSubject } from "./repositories/buildRepositoryConfig";
import { type Person, REPOS_WITHOUT_PEOPLE_OR_SUBJECT, type Repo, type RepositoryForm } from "./repositories/common";
import RepositoryFields from "./repositories/RepositoryFields";
import type { Tag } from "./repositories/Tags";
import useCrossrefFunders from "./useCrossrefFunders";

type RepositoryFormField = "repoChoice" | "title" | "description" | "subject" | "license" | "publish";

const atLeastThreeCharacters = v.pipe(v.string(), v.minLength(3));

/**
 * The rules for the answers given for a deposit to the given repository.
 */
const repositoryFormSchema = (repo: Repo) => {
  const needsPeopleAndSubject = !REPOS_WITHOUT_PEOPLE_OR_SUBJECT.has(repo.repoName);
  const people = needsPeopleAndSubject ? v.pipe(v.array(v.unknown()), v.nonEmpty()) : v.array(v.unknown());
  return v.object({
    title: atLeastThreeCharacters,
    description: atLeastThreeCharacters,
    subject: needsPeopleAndSubject ? v.pipe(v.string(), v.nonEmpty()) : v.string(),
    authors: people,
    contacts: people,
    funder: repo.repoName === "app.dryad" ? v.pipe(v.string(), v.nonEmpty()) : v.string(),
  });
};

export type RepositoryFormErrors = v.FlatErrors<ReturnType<typeof repositoryFormSchema>>;

/**
 * Validates the Repository step's answers against the rules of the chosen
 * repository. The subject counts only when that repository lists it, as only
 * then is it sent.
 *
 * @param repoList The repositories that the user can choose from.
 */
export const repositoryFormValidator =
  (repoList: ReadonlyArray<Repo>) =>
  ({ value }: { value: RepositoryForm }): RepositoryFormErrors | undefined => {
    const repo: Repo | undefined = repoList[value.repoChoice];
    // nothing is chosen when the chosen repository left a refreshed list
    if (!repo) return { root: ["No repository is chosen"] };
    return validateWith(repositoryFormSchema(repo))({
      value: {
        title: value.title,
        description: value.description,
        subject: chosenSubject(value, repo),
        authors: value.authors,
        contacts: value.contacts,
        funder: value.otherProperties.funder ?? "",
      },
    });
  };

type ExportRepoArgs = {
  form: ExportForm;
  // the issues found when the user last tapped Next on this pane, if any
  errors: RepositoryFormErrors | undefined;
  loadTags: () => Promise<void>;
};

const DmpSelector = ({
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
          </Collapse>
        </Grid>
      </Grid>
    ),
    repo.linkedDMPs,
  );
};

/**
 * The repositories that the user can deposit the export to.
 */
function RepositoryChoice({
  repoList,
  repoChoice,
  onChange,
}: {
  repoList: Array<Repo>;
  repoChoice: number;
  onChange: (value: string) => void;
}): React.ReactNode {
  const { t } = useTranslation("workspace");
  return (
    <FormControl component="fieldset">
      <FormLabel component="legend">{t("export.repositories.choiceLabel")}</FormLabel>
      <RadioGroup
        aria-label={t("export.repositories.labels.choice")}
        name="repoChoice"
        value={repoChoice.toString()}
        onChange={({ target: { value } }) => onChange(value)}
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
  );
}

const parseFunder = (funder: string | undefined): { name: string } | null => {
  if (!funder) return null;
  try {
    return JSON.parse(funder) as { name: string };
  } catch (e) {
    console.warn("Ignoring an unreadable Dryad funder", e);
    return null;
  }
};

function ExportRepo({ form: exportForm, errors, loadTags }: ExportRepoArgs): React.ReactNode {
  const form = useStore(exportForm.store, (state) => state.values.repositoryForm);
  const repoList = useStore(exportForm.store, (state) => state.values.exportConfig.repoData);
  const onFormChange = (changes: Partial<RepositoryForm>) => {
    exportForm.setFieldValue("repositoryForm", (answers) => ({ ...answers, ...changes }));
  };
  const { crossrefFunders, handleFetchCrossrefFunder } = useCrossrefFunders();
  // a new object on every render would make the funder field discard what the user is typing
  const funder = useMemo(() => parseFunder(form.otherProperties.funder), [form.otherProperties.funder]);

  useEffect(() => {
    void loadTags();
  }, []);

  const fieldErrors = errors?.nested ?? {};
  const submitAttempt = errors !== undefined;
  const inputValidations = {
    title: !fieldErrors.title,
    description: !fieldErrors.description,
    subject: !fieldErrors.subject,
    author: !fieldErrors.authors,
    contact: !fieldErrors.contacts,
    crossrefFunder: !fieldErrors.funder,
  };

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

  // nothing is chosen when the chosen repository left the list
  const repo: Repo | undefined = repoList[form.repoChoice];
  const license = repo ? chosenLicense(form, repo) : undefined;
  const licenseIndex = repo && license ? repo.license.licenses.indexOf(license) : 0;
  const fetchingTags = form.tagsStatus === "loading";

  return (
    <Grid container sx={{ flexDirection: "column", width: "100%" }} spacing={1}>
      <Grid size={12}>
        <RepositoryChoice
          repoList={repoList}
          repoChoice={form.repoChoice}
          onChange={(value) => handleChange({ target: { name: "repoChoice", value } })}
        />
      </Grid>
      <Grid>
        <Divider orientation="horizontal" />
      </Grid>
      <Grid>
        {repo && (
          <>
            <DmpSelector form={form} onFormChange={onFormChange} repo={repo} />
            <RepositoryFields
              repo={repo}
              values={{
                title: form.title,
                description: form.description,
                subject: chosenSubject(form, repo),
                license: licenseIndex,
                publish: form.publish,
                authors: form.authors,
                contacts: form.contacts,
                tags: form.tags,
                metadataLanguage: form.otherProperties.metadataLanguage ?? "",
                funder,
              }}
              inputValidations={inputValidations}
              submitAttempt={submitAttempt}
              handleChange={handleChange}
              handleMetadataLanguageChange={handleMetadataLanguageChange}
              updatePeople={updatePeople}
              onTagsChange={onTagsChange}
              fetchingTags={fetchingTags}
              crossrefFunders={crossrefFunders}
              handleCrossrefFunderChange={handleCrossrefFunderChange}
              handleFetchCrossrefFunder={handleFetchCrossrefFunder}
            />
          </>
        )}
      </Grid>
    </Grid>
  );
}

export default ExportRepo;
