import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { vi } from "vitest";

type JQueryWithTestDoubles = JQueryStatic & {
  get: ReturnType<typeof vi.fn>;
  post: ReturnType<typeof vi.fn>;
};

type JQueryFnWithFileUpload = JQueryStatic["fn"] & {
  fileupload: (this: JQuery, ...args: Array<unknown>) => JQuery;
};

type JQueryRequestChain = {
  fail: (handler: (...args: Array<unknown>) => void) => JQueryRequestChain;
  done: (handler: (...args: Array<unknown>) => void) => JQueryRequestChain;
  always: (handler: (...args: Array<unknown>) => void) => JQueryRequestChain;
};

type JQueryWindow = Window &
  typeof globalThis & {
    $: JQueryWithTestDoubles;
    jQuery: JQueryWithTestDoubles;
  };

export type LegacyEditorHarness = {
  $: JQueryWithTestDoubles;
  RS: Record<string, unknown>;
  activeEditor: {
    id: string;
    execCommand: ReturnType<typeof vi.fn>;
    getBody: () => HTMLDivElement;
    selection: { getRng: () => Range; setRng: (range: Range) => void };
  };
  editorBody: HTMLDivElement;
  execCommand: ReturnType<typeof vi.fn>;
  addFromGallery: ReturnType<typeof vi.fn>;
  fileUpload: ReturnType<typeof vi.fn>;
  blockPage: ReturnType<typeof vi.fn>;
  unblockPage: ReturnType<typeof vi.fn>;
  ajaxFailed: ReturnType<typeof vi.fn>;
  getFieldIdFromTextFieldId: ReturnType<typeof vi.fn>;
};

// Resolve from this file's location rather than process.cwd(): the jsdom test
// environment polyfills `process` (vite-plugin-node-polyfills), so
// `process.cwd()` returns "/" instead of the ui directory.
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WEBAPP_ROOT = path.resolve(__dirname, "../../../..");
const SCRIPTS_ROOT = path.resolve(WEBAPP_ROOT, "scripts");
const EDITOR_SCRIPTS_ROOT = path.resolve(SCRIPTS_ROOT, "pages/workspace/editor");
const JQUERY_PATH = path.resolve(SCRIPTS_ROOT, "bower_components/jquery/dist/jquery.js");

let jqueryLoaded = false;

function setGlobal(name: string, value: unknown) {
  Object.defineProperty(window, name, {
    configurable: true,
    writable: true,
    value,
  });
  Object.defineProperty(globalThis, name, {
    configurable: true,
    writable: true,
    value,
  });
}

function getJQueryWindow(): JQueryWindow {
  return window as JQueryWindow;
}

function ensureJQueryLoaded() {
  if (jqueryLoaded && (window as Partial<JQueryWindow>).$) {
    return;
  }

  // biome-ignore lint/security/noGlobalEval: initial biome migration
  window.eval(`${readFileSync(JQUERY_PATH, "utf8")}`);
  const jqueryWindow = getJQueryWindow();
  setGlobal("$", jqueryWindow.$);
  setGlobal("jQuery", jqueryWindow.jQuery);
  jqueryLoaded = true;
}

export function loadLegacyEditorScript(scriptName: string) {
  const scriptPath = path.resolve(EDITOR_SCRIPTS_ROOT, scriptName);
  // biome-ignore lint/security/noGlobalEval: initial biome migration
  window.eval(`${readFileSync(scriptPath, "utf8")}\n//# sourceURL=${scriptPath}`);
}

export function createJQueryRequestChain() {
  let failHandler: ((...args: Array<unknown>) => void) | undefined;
  let doneHandler: ((...args: Array<unknown>) => void) | undefined;
  let alwaysHandler: ((...args: Array<unknown>) => void) | undefined;

  const chain: JQueryRequestChain = {
    fail(handler) {
      failHandler = handler;
      return chain;
    },
    done(handler) {
      doneHandler = handler;
      return chain;
    },
    always(handler) {
      alwaysHandler = handler;
      return chain;
    },
  };

  return {
    chain,
    resolve(...args: Array<unknown>) {
      alwaysHandler?.(...args);
      doneHandler?.(...args);
    },
    reject(...args: Array<unknown>) {
      alwaysHandler?.(...args);
      failHandler?.(...args);
    },
  };
}

export function bootstrapLegacyEditorHarness(): LegacyEditorHarness {
  ensureJQueryLoaded();
  document.body.innerHTML = "";

  const $ = getJQueryWindow().$;
  const execCommand = vi.fn();
  const editorBody = document.createElement("div");
  let selectedRange = document.createRange();
  selectedRange.setStart(editorBody, 0);
  const activeEditor = {
    id: "textFieldId_11",
    execCommand,
    getBody: () => editorBody,
    selection: {
      getRng: () => selectedRange,
      setRng: (range: Range) => {
        selectedRange = range;
      },
    },
  };
  const addFromGallery = vi.fn();
  const fileUpload = vi.fn();
  const blockPage = vi.fn();
  const unblockPage = vi.fn();
  const ajaxFailed = vi.fn();
  const getFieldIdFromTextFieldId = vi.fn(() => "11");

  Object.defineProperty($, "get", {
    configurable: true,
    writable: true,
    value: vi.fn(),
  });
  Object.defineProperty($, "post", {
    configurable: true,
    writable: true,
    value: vi.fn(),
  });
  Object.defineProperty($.fn as JQueryFnWithFileUpload, "fileupload", {
    configurable: true,
    writable: true,
    value: function (this: JQuery, ...args: Array<unknown>) {
      fileUpload(...args);
      return this;
    },
  });

  const RS = {
    msg(key: string) {
      const messages: Record<string, string> = {
        "legacyjs.workspace.tinymcePaste.copyingContent": "Copying content",
        "legacyjs.workspace.tinymcePaste.copyingElements": "Copying elements in pasted content...",
      };
      return messages[key] ?? key;
    },
    createAbsoluteUrl(relPath = "") {
      return `${window.location.protocol}//${window.location.host}${relPath}`;
    },
    safelyParseHtmlInto$Html(html: string) {
      try {
        const virtualDoc = document.implementation.createHTMLDocument("virtual");
        const $virtualDiv = $("<div></div>", virtualDoc);
        $virtualDiv.append(html);
        return $virtualDiv.contents();
      } catch {
        return $("");
      }
    },
    convert$HtmlToHtmlString($html: JQuery) {
      let htmlString = "";
      $.each($html, function () {
        const element = $(this).get(0);
        if (!element) {
          return;
        }
        if (element.nodeType === Node.ELEMENT_NODE) {
          htmlString += (element as Element).outerHTML;
        } else if (element.nodeType === Node.TEXT_NODE) {
          htmlString += element.nodeValue ?? "";
        }
      });
      return htmlString;
    },
    getVersionIdFromGlobalId(globalId: string) {
      if (globalId.indexOf("v") > 0) {
        return globalId.split("v")[1];
      }
      return null;
    },
    tinymceInsertInternalLink: vi.fn(
      (
        id: string | number,
        globalId: string,
        name: string,
        editor: { execCommand: (...args: Array<unknown>) => void },
      ) => {
        editor.execCommand(
          "mceInsertContent",
          false,
          `<a data-record-id="${id}" href="/globalId/${globalId}">${name}</a>`,
        );
      },
    ),
    blockPage,
    unblockPage,
    ajaxFailed,
  };

  setGlobal("RS", RS);
  setGlobal("tinymce", { activeEditor });
  setGlobal("addFromGallery", addFromGallery);
  setGlobal("getFieldIdFromTextFieldId", getFieldIdFromTextFieldId);

  return {
    $,
    RS,
    activeEditor,
    editorBody,
    execCommand,
    addFromGallery,
    fileUpload,
    blockPage,
    unblockPage,
    ajaxFailed,
    getFieldIdFromTextFieldId,
  };
}
