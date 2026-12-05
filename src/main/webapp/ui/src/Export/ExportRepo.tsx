import Alert from "@mui/material/Alert";
import Collapse from "@mui/material/Collapse";
import Divider from "@mui/material/Divider";
import FormControl from "@mui/material/FormControl";
import FormControlLabel from "@mui/material/FormControlLabel";
import FormLabel from "@mui/material/FormLabel";
import Grid from "@mui/material/Grid";
import Radio from "@mui/material/Radio";
import RadioGroup from "@mui/material/RadioGroup";
import Switch from "@mui/material/Switch";
import { observable, runInAction } from "mobx";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import type { DEFAULT_STATE } from "@/Export/constants";
import DMPTableSmall from "../eln-dmp-integration/DMPTool/DMPTableSmall";
import { mapNullable } from "../util/Util";
import type { Validator } from "../util/Validator";
import {
  type DMPUserInternalId,
  type Person,
  REPOS_WITHOUT_PEOPLE_OR_SUBJECT,
  type Repo,
  type RepoDetails,
} from "./repositories/common";
import RepositoryFields from "./repositories/RepositoryFields";
import type { Tag } from "./repositories/Tags";
import useCrossrefFunders from "./useCrossrefFunders";
import useRepositoryTags from "./useRepositoryTags";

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
  state: typeof DEFAULT_STATE;
  validator: Validator;
  repoList: Array<Repo>;
  repoDetails: RepoDetails;
  updateRepoConfig: (repoDetails: RepoDetails) => void;
  fetchTags: () => Promise<Array<Tag>>;
};

const DmpSelector = observer(
  ({
    state,
    handleSwitch,
    repo,
  }: {
    state: { selectedPlans: Array<DMPUserInternalId>; linkDMP: boolean };
    handleSwitch: (foo: "linkDMP") => (event: { target: { checked: boolean } }) => void;
    repo: Repo;
  }) => {
    const { t } = useTranslation("workspace");
    const addSelectedPlan = (id: DMPUserInternalId) => {
      if (!state.selectedPlans.includes(id)) {
        runInAction(() => {
          state.selectedPlans = [...state.selectedPlans, id];
        });
      }
    };

    const removeSelectedPlan = (id: DMPUserInternalId) => {
      runInAction(() => {
        state.selectedPlans = state.selectedPlans.filter((planId) => planId !== id);
      });
    };

    return mapNullable(
      (dmps) => (
        <Grid container sx={{ width: "100%" }}>
          <Grid size={12}>
            <FormControlLabel
              control={
                <Switch
                  checked={state.linkDMP}
                  onChange={handleSwitch("linkDMP")}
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
            <Collapse in={state.linkDMP} component="div" collapsedSize={0}>
              <DMPTableSmall
                plans={dmps}
                selectedPlans={state.selectedPlans}
                addSelectedPlan={addSelectedPlan}
                removeSelectedPlan={removeSelectedPlan}
              />
              {repo.repoName === "app.zenodo" && state.selectedPlans.length > 1 && (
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

// Every repository except Digital Commons Data can be associated with DMPs
const REPOS_WITH_DMP_SELECTOR: ReadonlySet<string> = new Set([
  "app.dryad",
  "app.dataverse",
  "app.figshare",
  "app.zenodo",
]);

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
  onChange: (event: { target: { name: "repoChoice"; value: number } }) => void;
}): React.ReactNode {
  const { t } = useTranslation("workspace");
  return (
    <FormControl component="fieldset">
      <FormLabel component="legend">{t("export.repositories.choiceLabel")}</FormLabel>
      <RadioGroup
        aria-label={t("export.repositories.labels.choice")}
        name="repoChoice"
        value={repoChoice.toString()}
        // @ts-expect-error React event handlers are not parameterised by the name prop
        onChange={onChange}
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

function ExportRepo({
  state: upstreamState,
  validator,
  repoList,
  repoDetails,
  updateRepoConfig,
  fetchTags,
}: ExportRepoArgs): React.ReactNode {
  const [state] = useState(
    observable({
      inputValidations: STANDARD_VALIDATIONS,
      submitAttempt: false,
      repoChoice: repoDetails.repoChoice,
      title: repoDetails.meta.title,
      description: repoDetails.meta.description,
      subject: repoDetails.meta.subject,
      license: 0,
      publish: repoDetails.meta.publish,
      authors: repoDetails.meta.authors,
      contacts: repoDetails.meta.contacts,
      otherProperties: {},
      linkDMP: false,
      selectedPlans: [] as Array<DMPUserInternalId>,
      selectedFunder: {},
      tags: [] as Array<Tag>,
      metadataLanguage: "",
      exportToRaid: upstreamState.repositoryConfig.exportToRaid,
    }),
  );
  const fetchingTags = useRepositoryTags(fetchTags, (tags) => {
    runInAction(() => {
      state.tags = tags;
    });
  });

  useEffect(() => {
    validator.setValidFunc(() => {
      const repo = repoList[state.repoChoice];
      let validations: Record<string, boolean> = { ...STANDARD_VALIDATIONS };

      if (repo.repoName === "app.dryad") {
        validations = { ...DRYAD_VALIDATIONS };
        if (
          "funder" in state.otherProperties &&
          typeof state.otherProperties.funder === "string" &&
          state.otherProperties.funder.length !== 0
        )
          validations.crossrefFunder = true;
      }

      const needsPeopleAndSubject = !REPOS_WITHOUT_PEOPLE_OR_SUBJECT.has(repo.repoName);
      if (state.description.length > 2) validations.description = true;
      if (!needsPeopleAndSubject || state.subject !== "") validations.subject = true;
      if (state.title.length > 2) validations.title = true;
      if (!needsPeopleAndSubject || state.authors.length) validations.author = true;
      if (!needsPeopleAndSubject || state.contacts.length) validations.contact = true;

      runInAction(() => {
        state.inputValidations = validations as typeof STANDARD_VALIDATIONS | typeof DRYAD_VALIDATIONS;
        state.submitAttempt = true;
      });

      return Promise.resolve(
        [...Object.values(validations), !(repo.repoName === "app.zenodo" && state.selectedPlans.length > 1)].every(
          (b) => b,
        ),
      );
    });
  }, []);

  const getParams = () => {
    const repo = repoList[state.repoChoice];

    return {
      repoChoice: state.repoChoice,
      appName: repo.repoName,
      depositToRepository: true,
      repoCfg: repo.repoCfg,
      selectedDMPs: state.selectedPlans,
      meta: {
        title: state.title,
        description: state.description,
        subject: state.subject,
        licenseName: repo.license.licenses[state.license].licenseDefinition.name,
        licenseUrl: repo.license.licenses[state.license].licenseDefinition.url,
        authors: state.authors,
        contacts: state.contacts,
        publish: state.publish,
        otherProperties: state.otherProperties,
        tags: state.tags,
      },
      exportToRaid: state.exportToRaid,
    };
  };

  const updateRemoteConfig = () => {
    const params = getParams();
    updateRepoConfig(params);
  };

  const { crossrefFunders, handleFetchCrossrefFunder } = useCrossrefFunders(updateRemoteConfig);

  const handleChange = <Key extends keyof typeof state>(event: {
    target: { name: Key; value: (typeof state)[Key] };
  }) => {
    runInAction(() => {
      state[event.target.name] = event.target.value;
    });
    updateRemoteConfig();
  };

  const handleMetadataLanguageChange = (event: { target: { name: string; value: string } }) => {
    runInAction(() => {
      state.otherProperties = { metadataLanguage: event.target.value };
      state.metadataLanguage = event.target.value;
    });
    updateRemoteConfig();
  };

  const handleSwitch =
    <Key extends keyof typeof state>(name: Key): ((event: { target: { checked: boolean } }) => void) =>
    (event) => {
      runInAction(() => {
        // @ts-expect-error the type of state[name] might not be a boolean
        state[name] = event.target.checked;
      });
    };

  const updatePeople = (people: Array<Person>) => {
    runInAction(() => {
      state.authors = people.filter((person) => person.type === "Author");
      state.contacts = people.filter((person) => person.type === "Contact");
    });
    updateRemoteConfig();
  };

  const handleCrossrefFunderChange = (_: unknown, values: { name: string }) => {
    runInAction(() => {
      state.otherProperties = {
        funder: JSON.stringify(values),
      };
    });
    updateRemoteConfig();
  };

  const onTagsChange = ({ target: { value } }: { target: { value: Array<Tag> } }) => {
    runInAction(() => {
      state.tags = value;
    });
    updateRemoteConfig();
  };

  const repo: Repo = repoList[state.repoChoice];

  return (
    <Grid container sx={{ flexDirection: "column", width: "100%" }} spacing={1}>
      <Grid size={12}>
        <RepositoryChoice repoList={repoList} repoChoice={state.repoChoice} onChange={handleChange} />
      </Grid>
      <Grid>
        <Divider orientation="horizontal" />
      </Grid>
      <Grid>
        {REPOS_WITH_DMP_SELECTOR.has(repo.repoName) && (
          <DmpSelector state={state} handleSwitch={handleSwitch} repo={repo} />
        )}
        <RepositoryFields
          repo={repo}
          values={state}
          inputValidations={state.inputValidations}
          submitAttempt={state.submitAttempt}
          handleChange={handleChange}
          handleMetadataLanguageChange={handleMetadataLanguageChange}
          updatePeople={updatePeople}
          onTagsChange={onTagsChange}
          fetchingTags={fetchingTags}
          crossrefFunders={crossrefFunders}
          handleCrossrefFunderChange={handleCrossrefFunderChange}
          handleFetchCrossrefFunder={handleFetchCrossrefFunder}
        />
      </Grid>
    </Grid>
  );
}

export default observer(ExportRepo);
