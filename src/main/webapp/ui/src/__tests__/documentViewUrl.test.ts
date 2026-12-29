import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, describe, expect, it } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type GetDocumentViewUrl = (
  notebookId: number | null,
  recordId: number | null,
  grandParentId: number | null,
  withSettingsKey: boolean,
) => string;

const webapp = resolve(__dirname, "../../..");
let getDocumentViewUrl: GetDocumentViewUrl;

describe("getDocumentViewUrl", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/global.js"), "utf8"));
    runLegacyScript('var settingsKey = "abc";');
    getDocumentViewUrl = runLegacyScript("getDocumentViewUrl") as GetDocumentViewUrl;
  });

  it("starts the notebook query with ? when there is no grandparent folder", () => {
    expect(getDocumentViewUrl(153, 154, null, true)).toBe(
      "/notebookEditor/153?initialRecordToDisplay=154&settingsKey=abc",
    );
  });

  it("keeps the grandparent folder first when there is one", () => {
    expect(getDocumentViewUrl(153, 154, 1, true)).toBe(
      "/notebookEditor/153?grandParentId=1&initialRecordToDisplay=154&settingsKey=abc",
    );
  });

  it("adds no query to a notebook link without parameters", () => {
    expect(getDocumentViewUrl(153, null, null, false)).toBe("/notebookEditor/153");
  });
});
