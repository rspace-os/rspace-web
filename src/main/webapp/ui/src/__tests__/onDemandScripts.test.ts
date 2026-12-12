import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type TableExport = {
  getExportData: () => Record<string, { csv: Record<string, string> }>;
  export2file: (...args: Array<string>) => void;
};
type JQuery = {
  (target: unknown): { find: (selector: string) => unknown };
  fn: Record<string, unknown> & { tableExport?: (options: object) => TableExport };
};
type LegacyGlobals = typeof globalThis & {
  $: JQuery;
  RS: Record<string, unknown> & { loadScriptOnce: (url: string) => Promise<void> };
  Prism?: { manual?: boolean; highlightElement?: (element: Element) => void };
};

const legacy = globalThis as LegacyGlobals;
const PRISM_URL = "/scripts/prism.js?v=1";
const FILE_SAVER_URL = "/scripts/FileSaver.js?v=1";
const TABLE_EXPORT_URL = "/scripts/tableexport.js?v=1";

function loadScript(path: string) {
  runLegacyScript(readFileSync(resolve(__dirname, "../../../scripts", path), "utf8"));
}

function legacyFunction<T>(name: string): T {
  return runLegacyScript(name) as T;
}

/** jsdom does not fetch scripts: tests settle each injected script themselves. */
function injectedScripts(): Array<HTMLScriptElement> {
  return [...document.head.querySelectorAll<HTMLScriptElement>("script[src]")];
}

function injectedSources(): Array<string | null> {
  return injectedScripts().map((script) => script.getAttribute("src"));
}

function settle(src: string, event: "load" | "error", runScript = () => {}) {
  const script = injectedScripts().find((s) => s.getAttribute("src") === src);
  if (!script) throw new Error(`${src} was not injected`);
  if (event === "load") runScript();
  script.dispatchEvent(new Event(event));
}

const flush = () => new Promise((done) => setTimeout(done, 0));

describe("scripts loaded on first use", () => {
  beforeAll(() => {
    loadScript("bower_components/jquery/dist/jquery.min.js");
    loadScript("bower_components/jquery-ui/jquery-ui.min.js");
    loadScript("bower_components/jquery-tagit/js/tag-it.min.js");
    loadScript("global.js");
    legacy.RS.msg = legacyMsg;
    runLegacyScript(
      'var tagMetaData = ""; var isEditable = false; const enforceOntologies = false; const allowBioOntologies = false;',
    );
    const ready = legacy.$.fn.ready;
    legacy.$.fn.ready = () => legacy.$;
    loadScript("pages/coreEditor.js");
    legacy.$.fn.ready = ready;
  });

  beforeEach(() => {
    for (const script of document.head.querySelectorAll("script")) script.remove();
    legacy.RS._scriptLoads = {};
    delete legacy.Prism;
    delete legacy.$.fn.tableExport;
    document.body.innerHTML = `<div id="onDemandScripts" hidden data-prism="${PRISM_URL}"
      data-file-saver="${FILE_SAVER_URL}" data-table-export="${TABLE_EXPORT_URL}"></div>`;
  });

  describe("RS.loadScriptOnce", () => {
    it("injects one script for concurrent callers and resolves once it has run", async () => {
      const first = legacy.RS.loadScriptOnce("/scripts/a.js");
      const second = legacy.RS.loadScriptOnce("/scripts/a.js");
      expect(injectedSources()).toEqual(["/scripts/a.js"]);

      settle("/scripts/a.js", "load");
      await expect(first).resolves.toBeUndefined();
      await expect(second).resolves.toBeUndefined();
      await legacy.RS.loadScriptOnce("/scripts/a.js");
      expect(injectedSources()).toEqual(["/scripts/a.js"]);
    });

    it("rejects on a failed load and tries again on the next call", async () => {
      const failed = legacy.RS.loadScriptOnce("/scripts/a.js");
      settle("/scripts/a.js", "error");
      await expect(failed).rejects.toThrow("/scripts/a.js");
      expect(injectedSources()).toEqual([]);

      const retried = legacy.RS.loadScriptOnce("/scripts/a.js");
      settle("/scripts/a.js", "load");
      await expect(retried).resolves.toBeUndefined();
    });
  });

  describe("code highlighting", () => {
    const applyCodeSampleHighlights = (html: string) => {
      const field = document.createElement("div");
      field.innerHTML = html;
      document.body.append(field);
      return legacyFunction<(node: unknown) => Promise<void>>("applyCodeSampleHighlights")(legacy.$(field));
    };

    it("loads nothing for a field without code samples", async () => {
      await applyCodeSampleHighlights("<p>text</p><pre>plain</pre>");
      expect(injectedSources()).toEqual([]);
    });

    it("loads Prism in manual mode once, then highlights the field's code samples", async () => {
      const highlightElement = vi.fn<(element: Element) => void>();
      const done = applyCodeSampleHighlights('<pre class="language-java">a</pre><pre class="language-r">b</pre>');
      const doneToo = applyCodeSampleHighlights('<pre class="language-sql">c</pre>');

      expect(injectedSources()).toEqual([PRISM_URL]);
      expect(legacy.Prism?.manual).toBe(true);
      expect(highlightElement).not.toHaveBeenCalled();

      settle(PRISM_URL, "load", () => {
        legacy.Prism = { ...legacy.Prism, highlightElement };
      });
      await Promise.all([done, doneToo]);
      expect(highlightElement.mock.calls.map(([element]) => element.textContent)).toEqual(["a", "b", "c"]);
    });

    it("uses a Prism the page already loaded", async () => {
      const highlightElement = vi.fn<(element: Element) => void>();
      legacy.Prism = { highlightElement };
      await applyCodeSampleHighlights('<pre class="language-java">a</pre>');

      expect(injectedSources()).toEqual([]);
      expect(highlightElement).toHaveBeenCalledTimes(1);
    });
  });

  describe("table CSV download", () => {
    it("loads FileSaver, then tableexport, then exports the table as CSV", async () => {
      const export2file = vi.fn<(...args: Array<string>) => void>();
      const tableExport = vi.fn((_options: object) => ({
        getExportData: () => ({
          t1: { csv: { data: "a,b", mimeType: "text/csv", filename: "t1", fileExtension: ".csv" } },
        }),
        export2file,
      }));
      const field = document.createElement("div");
      field.innerHTML = '<table id="t1" class="rsCalcTable"><tr><td>a</td><td>b</td></tr></table>';
      document.body.append(field);
      legacyFunction<(tables: unknown) => void>("addDownloadButtonToTables")(legacy.$(field).find("table"));

      field.querySelector<HTMLElement>(".tableDownloadButton")?.click();
      expect(injectedSources()).toEqual([FILE_SAVER_URL]);

      settle(FILE_SAVER_URL, "load");
      await flush();
      expect(injectedSources()).toEqual([FILE_SAVER_URL, TABLE_EXPORT_URL]);
      expect(export2file).not.toHaveBeenCalled();

      settle(TABLE_EXPORT_URL, "load", () => {
        legacy.$.fn.tableExport = tableExport;
      });
      await flush();
      expect(tableExport).toHaveBeenCalledWith({
        formats: ["csv"],
        exportButtons: false,
        headers: false,
        ignoreCols: 0,
      });
      expect(export2file).toHaveBeenCalledWith("a,b", "text/csv", "t1", ".csv");
    });
  });
});
