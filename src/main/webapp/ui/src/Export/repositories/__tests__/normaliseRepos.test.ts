import { describe, expect, test } from "vitest";
import { normaliseRepos, type RepoUiConfig } from "../normaliseRepos";

const uiConfig = (repoName: string, options: RepoUiConfig["options"]): RepoUiConfig => ({
  repoName,
  displayName: repoName,
  subjects: [],
  license: { licenseRequired: false, otherLicensePermitted: false, licenses: [] },
  linkedDMPs: null,
  label: "Repository label",
  metadataLanguages: [{ title: "English", locale: "en" }],
  options,
});

describe("normaliseRepos", () => {
  test("Each Dataverse configuration becomes a repository of its own.", () => {
    const repos = normaliseRepos([
      uiConfig("app.dataverse", {
        "1": { _label: "First", metadataLanguages: [{ title: "German", locale: "de" }] },
        "2": { _label: "Second" },
      }),
    ]);
    expect(repos.map(({ repoCfg, label, metadataLanguages }) => ({ repoCfg, label, metadataLanguages }))).toEqual([
      { repoCfg: "1", label: "First", metadataLanguages: [{ title: "German", locale: "de" }] },
      { repoCfg: "2", label: "Second", metadataLanguages: undefined },
    ]);
  });
  test("A Dataverse integration without configurations offers no repository.", () => {
    expect(normaliseRepos([uiConfig("app.dataverse", {})])).toEqual([]);
  });
  test("Other repositories are offered once, with their own label and metadata languages.", () => {
    const [zenodo, ...others] = normaliseRepos([uiConfig("app.zenodo", { ZENODO: {} })]);
    expect(others).toHaveLength(0);
    expect(zenodo).toMatchObject({
      repoName: "app.zenodo",
      repoCfg: -1,
      label: "Repository label",
      metadataLanguages: [{ title: "English", locale: "en" }],
    });
    expect(zenodo).not.toHaveProperty("options");
  });
});
