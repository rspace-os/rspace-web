import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  bootstrapLegacyEditorHarness,
  type LegacyEditorHarness,
  loadLegacyEditorScript,
} from "./legacyEditorTestHarness";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const SCRIPTS_ROOT = path.resolve(__dirname, "../../../../scripts");

// global.js and coreEditor.js run page setup when loaded, so only the definitions under test are evaluated
function loadDefinition(relativePath: string, signature: string) {
  const source = readFileSync(path.resolve(SCRIPTS_ROOT, relativePath), "utf8");
  const start = source.indexOf(signature);
  const end = source.indexOf("\n}", start);
  if (start < 0 || end < 0) {
    throw new Error(`${signature} not found in ${relativePath}`);
  }
  // biome-ignore lint/security/noGlobalEval: evaluates a legacy script definition, like loadLegacyEditorScript
  window.eval(source.slice(start, source.indexOf("\n", end + 1)));
}

type InsertContentAfterFileUpload = (
  fieldId: string,
  result: Record<string, unknown>,
) => JQuery.Promise<unknown> | undefined;

describe("insertContentAfterFileUpload", () => {
  let harness: LegacyEditorHarness;
  let releaseTemplate: (template: string) => void;
  let insertedInto: Array<string>;
  const tinyMCE = { activeEditor: { id: "rtf_11", removed: false } };

  beforeEach(() => {
    harness = bootstrapLegacyEditorHarness();
    harness.getFieldIdFromTextFieldId.mockImplementation((id: string) => id.slice("rtf_".length));
    harness.$.get.mockImplementation((_url: string, success: (template: string) => void) => {
      releaseTemplate = success;
      return { fail: () => {} };
    });
    insertedInto = [];
    tinyMCE.activeEditor = { id: "rtf_11", removed: false };
    Object.assign(harness.RS, {
      tinymceInsertContent: () => insertedInto.push(tinyMCE.activeEditor.id),
    });
    Object.assign(window, {
      tinyMCE,
      Mustache: { render: (template: string) => template },
      canBeEditable: () => false,
    });
    loadDefinition("global.js", "RS.insertTemplateIntoTinyMCE = function");
    loadDefinition("pages/coreEditor.js", "function isFieldEditorActive(");
    loadLegacyEditorScript("documentEdit.js");
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  function uploadImageInto(fieldId: string) {
    const insert = (window as unknown as { insertContentAfterFileUpload: InsertContentAfterFileUpload })
      .insertContentAfterFileUpload;
    return insert(fieldId, { type: "Image", id: 5, name: "photo.png" });
  }

  it("inserts an uploaded image into its field once the template arrives", () => {
    const insertion = uploadImageInto("11");
    expect(insertion?.state()).toBe("pending");

    releaseTemplate("<img>");

    expect(insertedInto).toEqual(["rtf_11"]);
    expect(insertion?.state()).toBe("resolved");
  });

  it("does not insert an uploaded image into another field that became active while its template loaded", () => {
    vi.spyOn(console, "warn").mockImplementation(() => {});
    const insertion = uploadImageInto("11");
    tinyMCE.activeEditor = { id: "rtf_22", removed: false };

    releaseTemplate("<img>");

    expect(insertedInto).toEqual([]);
    expect(insertion?.state()).toBe("resolved");
  });
});
