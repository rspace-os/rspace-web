import type { DMPUserInternalId, Plan } from "@/eln-dmp-integration/linkedPlan";
import {
  PLACEHOLDER_PEOPLE_AND_SUBJECT,
  REPOS_WITHOUT_PEOPLE_OR_SUBJECT,
  type Repo,
  type RepoDetails,
  type RepositoryForm,
} from "./common";
import type { Tag } from "./Tags";

// a remembered tick can name a plan that is no longer listed
export const listedPlans = (
  selectedPlans: Array<DMPUserInternalId>,
  linkedDMPs: Array<Plan> | null,
): Array<DMPUserInternalId> =>
  selectedPlans.filter((id) => (linkedDMPs ?? []).some((plan) => plan.dmpUserInternalId === id));

export const plansToSend = (form: RepositoryForm, repo: Repo): Array<DMPUserInternalId> =>
  form.linkDMP ? listedPlans(form.selectedPlans, repo.linkedDMPs) : [];

/**
 * The tags once a lookup succeeds: those it returned, plus any the user added
 * while an earlier lookup had failed. An ontology term is listed once.
 */
export const tagsAfterLoad = (current: Array<Tag>, fetched: Array<Tag>): Array<Tag> => {
  // terms imported from a single-column ontology all have the URI "NONE"
  const termOf = (tag: Tag) =>
    JSON.stringify(tag.uri === "NONE" ? ["term", tag.vocabulary, tag.version, tag.value] : ["uri", tag.uri]);
  const listed = new Set<string>();
  return [...fetched, ...current].filter((tag) => {
    if (listed.has(termOf(tag))) return false;
    listed.add(termOf(tag));
    return true;
  });
};

/**
 * The licence shown and sent for the chosen repository: the one remembered by
 * name, or the repository's first licence when it does not list that name.
 */
export const chosenLicense = (form: RepositoryForm, repo: Repo): Repo["license"]["licenses"][number] | undefined =>
  repo.license.licenses.find(({ licenseDefinition }) => licenseDefinition.name === form.licenseName) ??
  repo.license.licenses[0];

/** The subject shown and sent: the remembered one when the chosen repository lists it, otherwise none. */
export const chosenSubject = (form: RepositoryForm, repo: Repo): string =>
  repo.subjects.some(({ name }) => name === form.subject) ? form.subject : "";

/**
 * Dataverse's metadata language and Dryad's funder are kept side by side, and each is sent only to its
 * repository. The language is sent only when the chosen Dataverse configuration lists it.
 */
const otherPropertiesFor = (
  repo: Repo,
  { metadataLanguage, funder }: RepositoryForm["otherProperties"],
): RepositoryForm["otherProperties"] => {
  if (
    repo.repoName === "app.dataverse" &&
    metadataLanguage &&
    repo.metadataLanguages?.some(({ locale }) => locale === metadataLanguage)
  )
    return { metadataLanguage };
  if (repo.repoName === "app.dryad" && funder) return { funder };
  return {};
};

/**
 * Builds the repository part of the export request from the Repository
 * step's answers, or null when the chosen repository is not listed.
 */
export function buildRepositoryConfig(form: RepositoryForm, repoList: ReadonlyArray<Repo>): RepoDetails | null {
  const repo = repoList[form.repoChoice];
  if (!repo) return null;
  const license = chosenLicense(form, repo);
  const meta = {
    title: form.title,
    description: form.description,
    subject: chosenSubject(form, repo),
    licenseName: license?.licenseDefinition.name ?? "",
    licenseUrl: license?.licenseDefinition.url ?? "",
    authors: form.authors,
    contacts: form.contacts,
    publish: form.publish,
    otherProperties: otherPropertiesFor(repo, form.otherProperties),
    tags: form.tags,
  };
  return {
    repoChoice: form.repoChoice,
    appName: repo.repoName,
    depositToRepository: true,
    repoCfg: repo.repoCfg,
    selectedDMPs: plansToSend(form, repo),
    meta: REPOS_WITHOUT_PEOPLE_OR_SUBJECT.has(repo.repoName) ? { ...meta, ...PLACEHOLDER_PEOPLE_AND_SUBJECT } : meta,
    exportToRaid: form.exportToRaid,
  };
}
