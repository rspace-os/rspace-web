/*
 * Each of the Repository components in this directory collect various pieces
 * of metadata to be attached to export and included by the backend in the
 * API calls to the repository services. These types model the metadata that
 * should be collected by each component as well as any information that the
 * system already knows about that may be of interest to the Repository
 * components.
 */

import type { DMPUserInternalId, Plan } from "@/eln-dmp-integration/linkedPlan";
import type { Tag } from "./Tags";

/**
 * The definition of a person when collecting metadata such as author and
 * contact.
 */
export type Person = {
  uniqueName: string;
  email: string;
  type: string;
};

/**
 * The definition of a repository, for the purposes of selecting one to
 * deposit to.
 */
export type Repo = {
  repoName: string;
  displayName: string;
  subjects: Array<{
    id: string | null;
    name: string;
    parentSubject: number | null;
  }>;
  license: {
    licenseRequired: boolean;
    otherLicensePermitted: boolean;
    licenses: Array<{
      licenseDefinition: { url: string; name: string };
      defaultLicense: boolean | null;
    }>;
  };

  /*
   * The set of DMPs from the user's Gallery, from which they can pick some to
   * associate with the export.
   */
  linkedDMPs: Array<Plan> | null;
  metadataLanguages?: { title: string; locale: string }[];
  label?: string;
  repoCfg: unknown;
};

/**
 * These are the standard fields that each of the Repositories have to
 * collect metadata about the export that the user is making. When the user
 * taps Next, ExportRepo validates each of them and sets these booleans to
 * true if the field passes all of the validations, and to false if any fail. Each of the Repo components in this
 * directory should render the respective fields in an error state when the
 * value in this object is false.
 */
export type StandardValidations = {
  description: boolean;
  title: boolean;
  author: boolean;
  contact: boolean;
  subject: boolean;
};

/**
 * The repository part of the export request, as the backend's
 * RepoDepositConfig reads it.
 */
export type RepoDetails = {
  repoChoice: number;
  appName: string;
  depositToRepository: boolean;
  repoCfg: unknown;
  selectedDMPs: Array<DMPUserInternalId>;
  meta: {
    title: string;
    description: string;
    subject: string;
    licenseName: string;
    licenseUrl: string;
    authors: Array<Person>;
    contacts: Array<Person>;
    publish: boolean;
    otherProperties: { metadataLanguage?: string; funder?: string };
    tags: Array<Tag>;
  };
  exportToRaid: boolean;
};

/**
 * Every answer the Repository step collects. The export form holds them so
 * that they survive the step being left and returned to; the request sent to
 * the server is built from them only when the user exports.
 */
export type RepositoryForm = {
  repoChoice: number;
  title: string;
  description: string;
  subject: string;
  /** Licences are remembered by name because each repository lists its own. */
  licenseName: string;
  publish: boolean;
  authors: Array<Person>;
  contacts: Array<Person>;
  otherProperties: { metadataLanguage?: string; funder?: string };
  tags: Array<Tag>;
  /** Whether the record tags of the records named by tagsRequestKey have loaded. */
  tagsStatus: "notLoaded" | "loading" | "loaded";
  /** The tagsRequestKey of the records whose tags `tags` holds or is loading, or null before any load. */
  tagsRequestKey: string | null;
  linkDMP: boolean;
  selectedPlans: Array<DMPUserInternalId>;
  exportToRaid: boolean;
};

/** The repoChoice when the chosen repository left a refreshed list, so the user must choose again. */
export const NO_REPOSITORY_CHOSEN = -1;

export const DEFAULT_REPOSITORY_FORM: RepositoryForm = {
  repoChoice: 0,
  title: "",
  description: "",
  subject: "",
  licenseName: "",
  publish: false,
  authors: [],
  contacts: [],
  otherProperties: {},
  tags: [],
  tagsStatus: "notLoaded",
  tagsRequestKey: null,
  linkDMP: false,
  selectedPlans: [],
  exportToRaid: false,
};

/*
 * The backend's RepoDepositMeta requires authors, contacts and a subject for
 * every deposit, but Zenodo and Digital Commons Data collect none of them and
 * their deposits ignore these values. Placeholders are added only to the
 * export request for these repositories, never to the export form's values,
 * so they cannot leak into another repository's form.
 */
export const REPOS_WITHOUT_PEOPLE_OR_SUBJECT: ReadonlySet<string> = new Set(["app.zenodo", "app.digitalCommonsData"]);

export const PLACEHOLDER_PEOPLE_AND_SUBJECT: {
  subject: string;
  authors: Array<Person>;
  contacts: Array<Person>;
} = {
  subject: "DUMMY_VALUE",
  authors: [{ uniqueName: "DUMMY_VALUE", email: "DUMMY_VALUE@example.com", type: "Author" }],
  contacts: [{ uniqueName: "DUMMY_VALUE", email: "DUMMY_VALUE@example.com", type: "Contact" }],
};
