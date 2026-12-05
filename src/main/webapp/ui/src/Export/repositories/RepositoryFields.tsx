import type { AutocompleteInputChangeReason } from "@mui/material/Autocomplete";
import { observer } from "mobx-react-lite";
import type React from "react";
import type { Person, Repo, StandardValidations } from "./common";
import DataverseRepo from "./DataverseRepo";
import DigitalCommonsDataRepo from "./DigitalCommonsDataRepo";
import DryadRepo, { type DryadValidations } from "./DryadRepo";
import FigshareRepo from "./FigshareRepo";
import type { Tag } from "./Tags";
import ZenodoRepo from "./ZenodoRepo";

type RepositoryFieldsArgs = {
  repo: Repo;
  values: {
    title: string;
    description: string;
    subject: string;
    license: number;
    publish: boolean;
    authors: Array<Person>;
    contacts: Array<Person>;
    tags: Array<Tag>;
    metadataLanguage: string;
  };
  inputValidations: StandardValidations | DryadValidations;
  submitAttempt: boolean;
  handleChange: (event: {
    target: { name: "title" | "description" | "subject" | "license" | "publish"; value: string };
  }) => void;
  handleMetadataLanguageChange: (event: { target: { name: string; value: string } }) => void;
  updatePeople: (people: Array<Person>) => void;
  onTagsChange: (event: { target: { value: Array<Tag> } }) => void;
  fetchingTags: boolean;
  crossrefFunders: Array<{ name: string }>;
  handleCrossrefFunderChange: (_unused: unknown, values: { name: string }) => void;
  handleFetchCrossrefFunder: (
    event: React.SyntheticEvent<Element, Event>,
    searchTerm: string,
    reason: AutocompleteInputChangeReason,
  ) => void;
};

/**
 * The metadata fields of the chosen repository.
 */
function RepositoryFields({
  repo,
  values,
  inputValidations,
  submitAttempt,
  handleChange,
  handleMetadataLanguageChange,
  updatePeople,
  onTagsChange,
  fetchingTags,
  crossrefFunders,
  handleCrossrefFunderChange,
  handleFetchCrossrefFunder,
}: RepositoryFieldsArgs): React.ReactNode {
  switch (repo.repoName) {
    case "app.dryad":
      return (
        <DryadRepo
          repo={repo}
          handleChange={handleChange}
          updatePeople={updatePeople}
          handleCrossrefFunderChange={handleCrossrefFunderChange}
          handleFetchCrossrefFunder={handleFetchCrossrefFunder}
          crossrefFunders={crossrefFunders}
          inputValidations={inputValidations as DryadValidations}
          submitAttempt={submitAttempt}
          contacts={values.contacts}
          authors={values.authors}
        />
      );
    case "app.dataverse":
      return (
        <DataverseRepo
          repo={repo}
          handleChange={handleChange}
          updatePeople={updatePeople}
          inputValidations={inputValidations}
          submitAttempt={submitAttempt}
          contacts={values.contacts}
          authors={values.authors}
          title={values.title}
          description={values.description}
          license={values.license}
          subject={values.subject}
          onTagsChange={onTagsChange}
          tags={values.tags}
          fetchingTags={fetchingTags}
          metadataLanguage={values.metadataLanguage}
          handleMetadataLanguageChange={handleMetadataLanguageChange}
        />
      );
    case "app.figshare":
      return (
        <FigshareRepo
          repo={repo}
          handleChange={handleChange}
          updatePeople={updatePeople}
          inputValidations={inputValidations}
          submitAttempt={submitAttempt}
          contacts={values.contacts}
          authors={values.authors}
          title={values.title}
          description={values.description}
          license={values.license}
          publish={values.publish}
          subject={values.subject}
        />
      );
    case "app.zenodo":
      return (
        <ZenodoRepo
          handleChange={handleChange}
          inputValidations={inputValidations}
          submitAttempt={submitAttempt}
          title={values.title}
          description={values.description}
          tags={values.tags}
          fetchingTags={fetchingTags}
          onTagsChange={onTagsChange}
        />
      );
    case "app.digitalCommonsData":
      return (
        <DigitalCommonsDataRepo
          handleChange={handleChange}
          inputValidations={inputValidations}
          submitAttempt={submitAttempt}
          title={values.title}
          description={values.description}
          tags={values.tags}
          fetchingTags={fetchingTags}
          onTagsChange={() => {}}
        />
      );
    default:
      return null;
  }
}

/*
 * The values are read here, rather than by ExportRepo, so this component
 * observes them for itself.
 */
export default observer(RepositoryFields);
