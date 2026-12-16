import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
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
  let toastmessage: ReturnType<typeof vi.fn>;
  const tinyMCE = { activeEditor: { id: "rtf_11", removed: false } };

  beforeAll(() => {
    bootstrapLegacyEditorHarness();
    // documentEdit.js can declare top-level consts, so it can only be evaluated once per file.
    loadLegacyEditorScript("documentEdit.js");
  });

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
      msg: legacyMsg,
      tinymceInsertContent: () => insertedInto.push(tinyMCE.activeEditor.id),
    });
    toastmessage = vi.fn();
    Object.defineProperty(harness.$.fn, "toastmessage", { configurable: true, writable: true, value: toastmessage });
    Object.assign(window, {
      tinyMCE,
      Mustache: { render: (template: string) => template },
      canBeEditable: () => false,
    });
    loadDefinition("global.js", "RS._entityMap = {");
    loadDefinition("global.js", "RS.escapeHtml = function");
    loadDefinition("global.js", "RS.insertTemplateIntoTinyMCE = function");
    loadDefinition("pages/coreEditor.js", "function isFieldEditorActive(");
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  function uploadImageInto(fieldId: string) {
    const insert = (window as unknown as { insertContentAfterFileUpload: InsertContentAfterFileUpload })
      .insertContentAfterFileUpload;
    return insert(fieldId, { type: "Image", id: 5, name: "<b>photo</b>.png" });
  }

  it("inserts an uploaded image into its field once the template arrives", () => {
    const insertion = uploadImageInto("11");
    expect(insertion?.state()).toBe("pending");

    releaseTemplate("<img>");

    expect(insertedInto).toEqual(["rtf_11"]);
    expect(insertion?.state()).toBe("resolved");
    expect(toastmessage).not.toHaveBeenCalled();
  });

  it("does not insert an uploaded image into another field that became active while its template loaded", () => {
    vi.spyOn(console, "warn").mockImplementation(() => {});
    const insertion = uploadImageInto("11");
    tinyMCE.activeEditor = { id: "rtf_22", removed: false };

    releaseTemplate("<img>");

    expect(insertedInto).toEqual([]);
    expect(insertion?.state()).toBe("resolved");
    expect(toastmessage).toHaveBeenCalledWith("showToast", {
      text: "&lt;b&gt;photo&lt;&#x2F;b&gt;.png was uploaded to the Gallery but not added to the document, because another field was selected or its field was closed. Add it from the Gallery.",
      type: "warning",
      sticky: true,
    });
  });
});
