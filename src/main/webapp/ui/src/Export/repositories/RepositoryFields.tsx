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
    funder: { name: string } | null;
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
  handleCrossrefFunderChange: (_unused: unknown, funder: { name: string } | null) => void;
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
          funder={values.funder}
          inputValidations={inputValidations as DryadValidations}
          submitAttempt={submitAttempt}
          contacts={values.contacts}
          authors={values.authors}
          title={values.title}
          description={values.description}
          subject={values.subject}
          license={values.license}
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

// the people and tags it hands on are the export dialog's observable arrays
export default observer(RepositoryFields);
