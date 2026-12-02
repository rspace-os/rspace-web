import type { Repo } from "./common";

type RepoOption = {
  _label?: string;
  metadataLanguages?: Repo["metadataLanguages"];
};

/**
 * A repository as the /repository/ajax/repo/uiConfig endpoint describes it.
 */
export type RepoUiConfig = Omit<Repo, "repoCfg"> & {
  options: Record<string, RepoOption>;
};

/**
 * Turns the configured repositories into the list the user chooses from,
 * with one entry for each Dataverse configuration.
 */
export function normaliseRepos(uiConfigs: ReadonlyArray<RepoUiConfig>): Array<Repo> {
  return uiConfigs.flatMap<Repo>((repo) => {
    const baseRepo = {
      repoName: repo.repoName,
      displayName: repo.displayName,
      subjects: repo.subjects,
      license: repo.license,
      linkedDMPs: repo.linkedDMPs,
    };

    if (repo.repoName === "app.dataverse") {
      /*
       * On the apps page, users can configure multiple dataverses, so
       * here we process that so each dataverse config is treated as a
       * separate repository. The `keys` for each option is the string
       * of a integer, and so too is `repoCfg`, but that is not really
       * an important detail.
       */
      const keys = Object.keys(repo.options);
      if (keys.length) {
        return keys.map<Repo>((k) => ({
          ...baseRepo,
          repoCfg: k,
          label: repo.options[k]?._label,
          metadataLanguages: repo.options[k]?.metadataLanguages,
        }));
      }
      return [];
    }

    /*
     * On the apps page, users can only configure a just one
     * destination for each of the other repository services so we
     * just copy the object from the API
     */
    return [
      {
        ...baseRepo,
        repoCfg: -1,
        label: repo.label,
        metadataLanguages: repo.metadataLanguages,
      },
    ];
  });
}
