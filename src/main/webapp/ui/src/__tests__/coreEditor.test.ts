import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";

type TagEvent = { preventDefault: () => void };
type TagitOptions = {
  preprocessTag: (value: string) => string;
  beforeTagAdded: (event: TagEvent, ui: { tagLabel: string }) => boolean | undefined;
  autocomplete: { select: (event: TagEvent, ui: { item: { value: string } }) => boolean };
};

const event: TagEvent = { preventDefault: () => {} };

/**
 * Runs the legacy editor's tag form against a stub jQuery and returns its
 * tag-it options, the tag text sent to the server and the messages shown.
 */
function loadTagForm(tagMetaData: string, assignedTags: Array<string>) {
  let options: TagitOptions | undefined;
  const savedTagTexts: Array<string> = [];
  const messages: Array<string> = [];
  const element = {
    text: () => assignedTags.join(","),
    html: () => element,
    hide: () => element,
    show: () => element,
    find: () => element,
    click: () => element,
    dialog: () => element,
    data: () => 1,
    ready: () => {},
    tagit: (arg: TagitOptions | string, value?: string) => {
      if (arg === "assignedTags") return [...assignedTags];
      if (arg === "createTag") {
        if (!options || value === undefined) throw new Error("tag-it was not initialised");
        options.beforeTagAdded(event, { tagLabel: options.preprocessTag(value) });
        return element;
      }
      options = arg as TagitOptions;
      return element;
    },
  };
  const messageElement = {
    html: (message: string) => {
      messages.push(message);
    },
  };
  const jquery = Object.assign(
    (selector: unknown) => (selector === "#tag-info-dialog-content" ? messageElement : element),
    {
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
    },
  );
  const sandbox: Record<string, unknown> = {
    $: jquery,
    RS: { msg: legacyMsg, escapeHtml: (value: string) => value },
    document: {},
    window: { addEventListener: () => {} },
    setTimeout: () => 0,
    console,
    tagMetaData,
    allowBioOntologies: false,
    enforceOntologies: false,
    isEditable: true,
  };
  runInNewContext(readFileSync(resolve(__dirname, "../../../scripts/pages/coreEditor.js"), "utf8"), sandbox);
  (sandbox.initTagForm as (selector: string) => void)("#tags");
  if (!options) throw new Error("tag-it was not initialised");
  return { options, savedTagTexts, messages };
}

describe("legacy editor tags", () => {
  it("encodes plain tags, but not ontology metadata, when a tag is added", () => {
    const ontologyTag =
      "term__RSP_EXTONT_URL_DELIM__https://example.org/term__RSP_EXTONT_NAME_DELIM__Vocabulary__RSP_EXTONT_VERSION_DELIM__1.0";
    const { options, savedTagTexts } = loadTagForm(`x/y,a__rspactags_comma__b,${ontologyTag}`, ["x/y", "a,b", "term"]);

    options.beforeTagAdded(event, { tagLabel: "new" });

    expect(savedTagTexts).toEqual([`x__rspactags_forsl__y,a__rspactags_comma__b,${ontologyTag},new`]);
  });

  it("adds a picked suggestion containing a slash, encoded", () => {
    const { options, savedTagTexts, messages } = loadTagForm("first", ["first"]);

    options.autocomplete.select(event, { item: { value: "x/y" } });

    expect(messages).toEqual([]);
    expect(savedTagTexts).toEqual(["first,x__rspactags_forsl__y"]);
  });

  it("rejects a typed tag containing a slash", () => {
    const { options, savedTagTexts, messages } = loadTagForm("first", ["first"]);

    expect(options.beforeTagAdded(event, { tagLabel: "x/y" })).toBe(false);

    expect(messages).toEqual(["Sorry, '/' is a forbidden character that you can't use in tags"]);
    expect(savedTagTexts).toEqual([]);
  });

  it("rejects a typed tag containing the escape text", () => {
    const { options, savedTagTexts, messages } = loadTagForm("first", ["first"]);

    expect(options.beforeTagAdded(event, { tagLabel: "x__rspactags_forsl__y" })).toBe(false);

    expect(messages).toEqual(["Sorry, '__rspactags_forsl__' is reserved text that you can't use in tags"]);
    expect(savedTagTexts).toEqual([]);
  });

  it("accepts a typed tag that only starts like an escape token", () => {
    const { options, savedTagTexts, messages } = loadTagForm("first", ["first"]);

    options.beforeTagAdded(event, { tagLabel: "batch__rspactags_control" });

    expect(messages).toEqual([]);
    expect(savedTagTexts).toEqual(["first,batch__rspactags_control"]);
  });
});
