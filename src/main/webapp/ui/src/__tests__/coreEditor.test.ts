import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";

type TagitOptions = {
  beforeTagAdded: (event: { preventDefault: () => void }, ui: { tagLabel: string }) => boolean | undefined;
};

/**
 * Runs the legacy editor's tag form against a stub jQuery and returns its
 * tag-it options and the tag text sent to the server.
 */
function loadTagForm(tagMetaData: string, assignedTags: Array<string>) {
  let options: TagitOptions | undefined;
  const savedTagTexts: Array<string> = [];
  const element = {
    text: () => assignedTags.join(","),
    html: () => element,
    hide: () => element,
    show: () => element,
    find: () => element,
    click: () => element,
    data: () => 1,
    ready: () => {},
    tagit: (arg: TagitOptions | string) => {
      if (arg === "assignedTags") return [...assignedTags];
      options = arg as TagitOptions;
      return element;
    },
  };
  const jquery = Object.assign(() => element, {
    trim: (value: string) => value.trim(),
    each: (values: Array<string>, callback: (key: number, value: string) => void) => {
      values.forEach((value, key) => {
        callback(key, value);
      });
    },
    post: (_url: string, data: { tagtext: string }) => {
      savedTagTexts.push(data.tagtext);
      return { fail: () => {} };
    },
  });
  const sandbox: Record<string, unknown> = {
    $: jquery,
    RS: { msg: legacyMsg, escapeHtml: (value: string) => value },
    document: {},
    window: { addEventListener: () => {} },
    console,
    tagMetaData,
    allowBioOntologies: false,
    enforceOntologies: false,
    isEditable: true,
  };
  runInNewContext(readFileSync(resolve(__dirname, "../../../scripts/pages/coreEditor.js"), "utf8"), sandbox);
  (sandbox.initTagForm as (selector: string) => void)("#tags");
  if (!options) throw new Error("tag-it was not initialised");
  return { options, savedTagTexts };
}

describe("legacy editor tags", () => {
  it("encodes plain tags, but not ontology metadata, when a tag is added", () => {
    const ontologyTag =
      "term__RSP_EXTONT_URL_DELIM__https://example.org/term__RSP_EXTONT_NAME_DELIM__Vocabulary__RSP_EXTONT_VERSION_DELIM__1.0";
    const { options, savedTagTexts } = loadTagForm(`x/y,a__rspactags_comma__b,${ontologyTag}`, ["x/y", "a,b", "term"]);

    options.beforeTagAdded({ preventDefault: () => {} }, { tagLabel: "new" });

    expect(savedTagTexts).toEqual([`x__rspactags_forsl__y,a__rspactags_comma__b,${ontologyTag},new`]);
  });
});
