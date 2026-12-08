import { describe, expect, test } from "vitest";
import type { Plan } from "@/eln-dmp-integration/linkedPlan";
import { buildRepositoryConfig, tagsAfterLoad } from "../buildRepositoryConfig";
import { DEFAULT_REPOSITORY_FORM, PLACEHOLDER_PEOPLE_AND_SUBJECT, type Repo } from "../common";

const CC0 = { url: "https://creativecommons.org/publicdomain/zero/1.0/", name: "CC-0" };
const CC_BY = { url: "https://creativecommons.org/licenses/by/4.0/", name: "CC-BY" };
const plan = (id: number): Plan => ({
  dmpUserInternalId: id,
  dmpTitle: `Plan ${id}`,
  dmpId: `plan-${id}`,
  platformName: "DMPTool",
  writeBackStatus: "OK",
});
const mkRepo = (repoName: string): Repo => ({
  repoName,
  displayName: repoName,
  subjects: [{ id: null, name: "Physics", parentSubject: null }],
  metadataLanguages: [{ title: "French", locale: "fr" }],
  license: {
    licenseRequired: true,
    otherLicensePermitted: false,
    licenses: [CC0, CC_BY].map((licenseDefinition) => ({ licenseDefinition, defaultLicense: null })),
  },
  linkedDMPs: [plan(1), plan(2)],
  repoCfg: "3",
});
const meta = (config: ReturnType<typeof buildRepositoryConfig>) => {
  if (!config) throw new Error("no repository part was built");
  return config.meta;
};

describe("buildRepositoryConfig", () => {
  test("sends the licence chosen by name, with its URL", () => {
    const config = buildRepositoryConfig({ ...DEFAULT_REPOSITORY_FORM, licenseName: "CC-BY" }, [
      mkRepo("app.dataverse"),
    ]);
    expect(meta(config)).toMatchObject({ licenseName: "CC-BY", licenseUrl: CC_BY.url });
  });

  test("sends the repository's first licence when the chosen name is not listed", () => {
    const config = buildRepositoryConfig({ ...DEFAULT_REPOSITORY_FORM, licenseName: "MIT" }, [mkRepo("app.dataverse")]);
    expect(meta(config)).toMatchObject({ licenseName: "CC-0", licenseUrl: CC0.url });
  });

  test("targets the chosen repository and its configuration", () => {
    const config = buildRepositoryConfig({ ...DEFAULT_REPOSITORY_FORM, repoChoice: 1 }, [
      mkRepo("app.dataverse"),
      mkRepo("app.figshare"),
    ]);
    expect(config).toMatchObject({ appName: "app.figshare", repoCfg: "3", depositToRepository: true, repoChoice: 1 });
  });

  test.each(["app.zenodo", "app.digitalCommonsData"])("adds the placeholder people and subject for %s", (repoName) => {
    const config = buildRepositoryConfig(DEFAULT_REPOSITORY_FORM, [mkRepo(repoName)]);
    expect(meta(config)).toMatchObject(PLACEHOLDER_PEOPLE_AND_SUBJECT);
  });

  test("sends the user's people and subject for other repositories", () => {
    const author = { uniqueName: "Ada", email: "ada@example.com", type: "Author" };
    const config = buildRepositoryConfig({ ...DEFAULT_REPOSITORY_FORM, subject: "Physics", authors: [author] }, [
      mkRepo("app.dataverse"),
    ]);
    expect(meta(config)).toMatchObject({ subject: "Physics", authors: [author] });
  });

  test("sends ticked plans only while plan association is on, and only those still listed", () => {
    const repos = [mkRepo("app.dataverse")];
    const ticked = { ...DEFAULT_REPOSITORY_FORM, selectedPlans: [2, 99] };
    expect(buildRepositoryConfig({ ...ticked, linkDMP: true }, repos)).toMatchObject({ selectedDMPs: [2] });
    expect(buildRepositoryConfig({ ...ticked, linkDMP: false }, repos)).toMatchObject({ selectedDMPs: [] });
  });

  test("builds the whole request from a fully filled form", () => {
    const author = { uniqueName: "Ada", email: "ada@example.com", type: "Author" };
    const contact = { uniqueName: "Bo", email: "bo@example.com", type: "Contact" };
    const hela = { value: "HeLa", vocabulary: "test", uri: "http://example.org/HeLa", version: "1" };
    const config = buildRepositoryConfig(
      {
        ...DEFAULT_REPOSITORY_FORM,
        repoChoice: 1,
        title: "My data",
        description: "About my data",
        subject: "Physics",
        licenseName: "CC-BY",
        publish: true,
        authors: [author],
        contacts: [contact],
        otherProperties: { funder: '{"name":"NSF"}' },
        tags: [hela],
        linkDMP: true,
        selectedPlans: [1],
        exportToRaid: true,
      },
      [mkRepo("app.dataverse"), mkRepo("app.figshare")],
    );
    expect(config).toEqual({
      repoChoice: 1,
      appName: "app.figshare",
      depositToRepository: true,
      repoCfg: "3",
      selectedDMPs: [1],
      meta: {
        title: "My data",
        description: "About my data",
        subject: "Physics",
        licenseName: "CC-BY",
        licenseUrl: CC_BY.url,
        authors: [author],
        contacts: [contact],
        publish: true,
        otherProperties: {},
        tags: [hela],
      },
      exportToRaid: true,
    });
  });

  test.each([
    ["app.dataverse", { metadataLanguage: "fr" }],
    ["app.dryad", { funder: '{"name":"NSF"}' }],
    ["app.figshare", {}],
  ])("sends only the other properties %s uses", (repoName, expected) => {
    const form = { ...DEFAULT_REPOSITORY_FORM, otherProperties: { metadataLanguage: "fr", funder: '{"name":"NSF"}' } };
    expect(meta(buildRepositoryConfig(form, [mkRepo(repoName)])).otherProperties).toEqual(expected);
  });

  test("sends no subject when the chosen repository does not list the remembered one", () => {
    const config = buildRepositoryConfig({ ...DEFAULT_REPOSITORY_FORM, subject: "Astronomy" }, [
      mkRepo("app.dataverse"),
    ]);
    expect(meta(config).subject).toBe("");
  });

  test("sends no metadata language that the Dataverse configuration does not list", () => {
    const form = { ...DEFAULT_REPOSITORY_FORM, otherProperties: { metadataLanguage: "de" } };
    expect(meta(buildRepositoryConfig(form, [mkRepo("app.dataverse")])).otherProperties).toEqual({});
  });

  test("builds no repository part when no repository is listed", () => {
    expect(buildRepositoryConfig(DEFAULT_REPOSITORY_FORM, [])).toBeNull();
  });
});

describe("tagsAfterLoad", () => {
  const tag = (value: string) => ({ value, vocabulary: "test", uri: `http://example.org/${value}`, version: "1" });

  test("a tag added while the lookup failed is kept next to the tags the retry returns", () => {
    expect(tagsAfterLoad([tag("HeLa")], [tag("BT-20 cell")])).toEqual([tag("BT-20 cell"), tag("HeLa")]);
  });

  test("a tag both added and returned is listed once", () => {
    expect(tagsAfterLoad([tag("HeLa")], [tag("HeLa")])).toEqual([tag("HeLa")]);
  });

  test("an added tag with the same ontology term as a returned one is listed once, as returned", () => {
    expect(tagsAfterLoad([{ ...tag("HeLa"), value: "HeLa cells" }], [tag("HeLa")])).toEqual([tag("HeLa")]);
  });

  test("returned tags with the same ontology term are listed once, as first returned", () => {
    expect(tagsAfterLoad([], [tag("HeLa"), { ...tag("HeLa"), value: "HeLa cells" }])).toEqual([tag("HeLa")]);
  });

  test("distinct terms from an ontology without URIs are all kept", () => {
    const noUri = (value: string) => ({ ...tag(value), uri: "NONE" });
    expect(tagsAfterLoad([noUri("tag2")], [noUri("tag1"), noUri("tag3")])).toEqual([
      noUri("tag1"),
      noUri("tag3"),
      noUri("tag2"),
    ]);
  });

  test("terms without URIs whose version and value only match when joined are both kept", () => {
    const noUri = (version: string, value: string) => ({ value, vocabulary: "Markers", uri: "NONE", version });
    expect(tagsAfterLoad([noUri("2025|curated", "CD4")], [noUri("2025", "curated|CD4")])).toEqual([
      noUri("2025", "curated|CD4"),
      noUri("2025|curated", "CD4"),
    ]);
  });

  test("with nothing added, the returned tags are used", () => {
    expect(tagsAfterLoad([], [tag("HeLa")])).toEqual([tag("HeLa")]);
  });
});
