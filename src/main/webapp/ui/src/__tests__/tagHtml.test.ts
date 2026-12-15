import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type JQuery = {
  (selector: string): { tagit: (method: string, arg?: string) => unknown; find: (s: string) => unknown };
  fn: Record<string, unknown>;
  post: (url: string, data: Record<string, string>) => unknown;
};
type LegacyGlobals = typeof globalThis & {
  $: JQuery;
  RS: Record<string, unknown> & { unescape: (text: string) => string };
};

const legacy = globalThis as LegacyGlobals;
const URL_DELIM = "__RSP_EXTONT_URL_DELIM__";
const NAME_DELIM = "__RSP_EXTONT_NAME_DELIM__";
const VERSION_DELIM = "__RSP_EXTONT_VERSION_DELIM__";

function loadScript(path: string) {
  runLegacyScript(readFileSync(resolve(__dirname, "../../../scripts", path), "utf8"));
}

/** coreEditor.js and the pages declare these with const/let, so they are global bindings, not window properties. */
function global<T>(name: string): T {
  return runLegacyScript(name) as T;
}

function ontologyTag(label: string, ontology: string) {
  return `${label}${URL_DELIM}http://o.org/term?a=1&b=2${NAME_DELIM}${ontology}${VERSION_DELIM}1`;
}

describe("tag HTML", () => {
  const posted: Array<Record<string, string>> = [];

  beforeAll(() => {
    loadScript("bower_components/jquery/dist/jquery.min.js");
    loadScript("bower_components/jquery-ui/jquery-ui.min.js");
    loadScript("bower_components/jquery-tagit/js/tag-it.min.js");
    loadScript("global.js");
    legacy.RS.msg = legacyMsg;
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText: () => Promise.resolve() },
      configurable: true,
    });
    runLegacyScript(
      'var tagMetaData = ""; var isEditable = true; const enforceOntologies = false; const allowBioOntologies = false;',
    );
    const ready = legacy.$.fn.ready;
    legacy.$.fn.ready = () => legacy.$;
    loadScript("pages/coreEditor.js");
    legacy.$.fn.ready = ready;
    legacy.$.post = (_url: string, data: Record<string, string>) => {
      posted.push(data);
      return { fail: () => undefined };
    };
  });

  beforeEach(() => {
    document.body.innerHTML = '<div id="notebookTags"></div>';
    posted.length = 0;
  });

  it("decodes escaped text without making elements", () => {
    expect(legacy.RS.unescape("&lt;b&gt;R&amp;D&lt;/b&gt;")).toBe("<b>R&D</b>");
    expect(legacy.RS.unescape("<img src=x onerror=alert(1)>")).toBe("<img src=x onerror=alert(1)>");
  });

  it("shows tag pills as text", () => {
    global<(tags: string) => void>("setUpViewModeInfo")('R&D,<img src=x onerror=alert(1)>,say "hi"');

    const tags = document.getElementById("notebookTags");
    expect(tags?.querySelector("img")).toBeNull();
    expect(tags).toHaveTextContent('R&D <img src=x onerror=alert(1)> say "hi"');
  });

  it("keeps the ontology icon's id as the raw label", () => {
    const label = `it's "R&D"`;
    runLegacyScript(`tagMetaData = ${JSON.stringify(ontologyTag(label, "Onto"))}`);
    global<(selector: string) => string[]>("initTagMetaData")("#notebookTags");

    global<(tags: string) => void>("setUpViewModeInfo")(label);

    const icon = document.querySelector("#notebookTags svg");
    expect(icon).toHaveAttribute("id", label);
    expect(document.querySelector("#notebookTags")).toHaveTextContent(label);
  });

  it("shows ontology details as text", () => {
    const tagWithMeta = `<b>x</b>${URL_DELIM}http://o.org/?a=1&b=2${NAME_DELIM}R&D <i>onto</i>${VERSION_DELIM}1`;
    const dialog = document.createElement("div");

    dialog.innerHTML = global<(t: string) => string>("formatTagDisplayString")(tagWithMeta);

    expect(dialog.querySelector("i")).toBeNull();
    expect(dialog).toHaveTextContent("<b>x</b> - ontology: R&D <i>onto</i>, version: 1, uri:http://o.org/?a=1&b=2");
  });

  it("edits and saves tags as raw text", () => {
    const meta = ontologyTag("R&D", "Research & <i>Dev</i>");
    runLegacyScript(`tagMetaData = ${JSON.stringify(`plain,${meta}`)}`);
    global<(tags: string) => void>("setUpViewModeInfo")("plain,R&D");

    global<(selector: string) => void>("initTagForm")("#notebookTags");
    legacy.$("#notebookTags").tagit("createTag", "new & 'one'");

    const labels = legacy.$("#notebookTags").tagit("assignedTags");
    expect(labels).toEqual(["plain", "R&D", "new & 'one'"]);
    expect(document.querySelector("#notebookTags i")).toBeNull();
    expect(posted.at(-1)?.tagtext).toBe(`plain,${meta},new & 'one'`);
  });
});
