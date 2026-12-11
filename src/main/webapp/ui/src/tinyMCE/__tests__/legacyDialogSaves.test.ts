import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { bootstrapLegacyEditorHarness } from "./legacyEditorTestHarness";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const SCRIPTS_ROOT = path.resolve(__dirname, "../../../../scripts");

type Request = {
  method: "GET" | "POST";
  url: string;
  data: unknown;
  deferred: JQuery.Deferred<unknown>;
};

type Fn = ReturnType<typeof vi.fn>;
type DialogEditor = ReturnType<typeof dialogEditor>;
type LegacyDialog = { init(ed: DialogEditor): void; insert(ed: DialogEditor): void };

/** The globals the legacy scripts declare or expect. */
type Legacy = typeof globalThis & {
  tinymceDialogUtils: { getContextPath(): string; msg(key: string): string; showErrorAlert: Fn };
  Mustache: { render: Fn };
  Zwibbler: { addButton: Fn; create: Fn };
  commentsDialog: LegacyDialog;
  mathjaxDialog: LegacyDialog;
  sketchDialog: LegacyDialog;
  snippetDialog: { init(): void; saveSnippet(ed: DialogEditor): void };
  hotDialog: LegacyDialog;
  Handsontable: unknown;
  tinymce: unknown;
  RS: { msg: typeof legacyMsg; submitIconUpload(cfg: object): void } & Record<string, unknown>;
  AppContext_Glbal: string;
  recordId: string;
  lockedFormId: string;
  wasAutosaved: boolean;
  createURL(url: string): string;
  initFormLockRelease(): void;
  saveForm(): void;
  changeOrder(): void;
  initCommentDialog(): void;
  initUploadImageDialog(): void;
  photoSnapped: boolean;
};
const legacy = globalThis as Legacy;

let $: JQueryStatic;
let requests: Array<Request>;
const addedWindowListeners: Array<[string, EventListenerOrEventListenerObject]> = [];

/**
 * Evaluates a legacy script in the window. Document-ready handlers are returned instead of run, so a
 * test decides what initialises.
 */
function loadScript(relativePath: string): Array<() => void> {
  const readyHandlers: Array<() => void> = [];
  const ready = $.fn.ready;
  $.fn.ready = function (this: JQuery, handler: () => void) {
    readyHandlers.push(handler);
    return this;
  } as typeof ready;
  try {
    const scriptPath = path.resolve(SCRIPTS_ROOT, relativePath);
    // biome-ignore lint/security/noGlobalEval: legacy scripts declare globals the tests call
    window.eval(`${readFileSync(scriptPath, "utf8")}\n//# sourceURL=${scriptPath}`);
  } finally {
    $.fn.ready = ready;
  }
  return readyHandlers;
}

/** Runs code that registers document-ready handlers, running the handlers straight away. */
function runNow(init: () => void) {
  const ready = $.fn.ready;
  $.fn.ready = function (this: JQuery, handler: () => void) {
    handler();
    return this;
  } as typeof ready;
  try {
    init();
  } finally {
    $.fn.ready = ready;
  }
}

type DialogOptions = {
  buttons: Record<string, (this: HTMLElement, event: Event) => void>;
  open?: (this: HTMLElement) => void;
  beforeClose?: (this: HTMLElement) => boolean;
  close?: (this: HTMLElement) => void;
};

/** A minimal jQuery UI dialog: real buttons in a button pane, and open, close, isOpen and widget. */
function fakeJQueryUiDialog() {
  const options = new Map<HTMLElement, DialogOptions>();
  const opened = new Set<HTMLElement>();
  Object.defineProperty($.fn, "dialog", {
    configurable: true,
    writable: true,
    value: function (this: JQuery, arg: DialogOptions | string) {
      const el = this[0] as HTMLElement;
      if (typeof arg === "object") {
        options.set(el, arg);
        const widget = document.createElement("div");
        el.replaceWith(widget);
        widget.append(el);
        const pane = document.createElement("div");
        pane.className = "ui-dialog-buttonpane";
        for (const [label, handler] of Object.entries(arg.buttons)) {
          const button = document.createElement("button");
          button.textContent = label;
          button.addEventListener("click", (event) => handler.call(el, event));
          pane.append(button);
        }
        widget.append(pane);
      } else if (arg === "widget") {
        return $(el.parentElement as HTMLElement);
      } else if (arg === "isOpen") {
        return opened.has(el);
      } else if (arg === "open") {
        opened.add(el);
        options.get(el)?.open?.call(el);
      } else if (arg === "close") {
        if (options.get(el)?.beforeClose?.call(el) === false) {
          return this;
        }
        opened.delete(el);
        options.get(el)?.close?.call(el);
      }
      return this;
    },
  });
}

/** Records each $.get / $.post and returns a deferred the test settles by hand. */
function fakeAjax() {
  const record =
    (method: Request["method"]) =>
    (url: string, ...rest: Array<unknown>) => {
      const success = rest.find((arg) => typeof arg === "function") as ((data: unknown) => void) | undefined;
      const data = typeof rest[0] === "object" ? rest[0] : undefined;
      const deferred = $.Deferred<unknown>();
      if (success) {
        deferred.done(success);
      }
      requests.push({ method, url, data, deferred });
      return deferred.promise();
    };
  const get = $.get as unknown as ReturnType<typeof vi.fn>;
  const post = $.post as unknown as ReturnType<typeof vi.fn>;
  get.mockImplementation(record("GET"));
  post.mockImplementation(record("POST"));
}

function only(method: Request["method"], urlPart: string): Request {
  const matching = requests.filter((r) => r.method === method && r.url.includes(urlPart));
  expect(matching).toHaveLength(1);
  return matching[0];
}

function count(method: Request["method"], urlPart: string) {
  return requests.filter((r) => r.method === method && r.url.includes(urlPart)).length;
}

function dialogEditor(node: Element = document.createElement("p")) {
  return {
    id: "rtf_11",
    execCommand: vi.fn(),
    selection: { getNode: () => node },
    windowManager: { close: vi.fn() },
    fire: vi.fn(),
  };
}

beforeEach(() => {
  const harness = bootstrapLegacyEditorHarness();
  $ = harness.$;
  requests = [];
  fakeAjax();
  $.ajaxSetup({ async: true });
  legacy.tinymceDialogUtils = {
    getContextPath: () => "",
    msg: (key: string) => key,
    showErrorAlert: vi.fn(),
  };
  legacy.Mustache = { render: vi.fn(() => "<span>rendered</span>") };
  const addEventListener = window.addEventListener.bind(window);
  vi.spyOn(window, "addEventListener").mockImplementation((type, listener, options) => {
    if (listener) {
      addedWindowListeners.push([type, listener]);
    }
    addEventListener(type, listener, options);
  });
});

afterEach(() => {
  for (const [type, listener] of addedWindowListeners.splice(0)) {
    window.removeEventListener(type, listener);
  }
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("comment dialog", () => {
  function setUpNewComment() {
    document.body.innerHTML = `
      <span class="fieldIdComment" data-id="11"></span>
      <textarea id="commentText" class="newComment">A comment</textarea>`;
    loadScript("externalTinymcePlugins/comments/script.js");
    return dialogEditor();
  }

  it("comment insert fetches the template before writing", () => {
    const ed = setUpNewComment();

    legacy.commentsDialog.insert(ed);

    only("GET", "/fieldTemplates/ajax/commentLink");
    expect(count("POST", "insertComment")).toBe(0);

    only("GET", "commentLink").deferred.resolve("<img/>");
    only("POST", "/workspace/editor/structuredDocument/insertComment").deferred.resolve({ data: 5 });

    expect(ed.execCommand).toHaveBeenCalledWith("mceInsertContent", false, "<span>rendered</span>");
    expect(ed.windowManager.close).toHaveBeenCalledTimes(1);
    expect($.ajaxSettings.async).toBe(true);
  });

  it("comment insert ignores a second Save while the chain is in flight", () => {
    const ed = setUpNewComment();

    legacy.commentsDialog.insert(ed);
    legacy.commentsDialog.insert(ed);
    only("GET", "commentLink").deferred.resolve("<img/>");
    legacy.commentsDialog.insert(ed);

    expect(count("GET", "commentLink")).toBe(1);
    expect(count("POST", "insertComment")).toBe(1);
  });

  it("comment template failure writes nothing and keeps the dialog open", () => {
    const ed = setUpNewComment();

    legacy.commentsDialog.insert(ed);
    only("GET", "commentLink").deferred.reject();

    expect(count("POST", "insertComment")).toBe(0);
    expect(ed.windowManager.close).not.toHaveBeenCalled();
    expect(legacy.tinymceDialogUtils.showErrorAlert).toHaveBeenCalledWith("legacyjs.tinymce.comments.insertFailed");

    legacy.commentsDialog.insert(ed);
    expect(count("GET", "commentLink")).toBe(2);
  });

  it("the comment is read-only while saving and editable again after a failure", () => {
    const ed = setUpNewComment();
    const commentText = within(document.body).getByRole("textbox");

    legacy.commentsDialog.insert(ed);
    expect(commentText).toHaveAttribute("readonly");
    expect(ed.fire).toHaveBeenLastCalledWith("comments-save-start");

    only("GET", "commentLink").deferred.reject();
    expect(commentText).not.toHaveAttribute("readonly");
    expect(ed.fire).toHaveBeenLastCalledWith("comments-save-end");

    legacy.commentsDialog.insert(ed);
    expect(commentText).toHaveAttribute("readonly");
  });
});

describe("comment dialog plugin", () => {
  type UrlDialogConfig = { onAction(api: unknown, button: { name: string }): void; onClose(): void };

  function openCommentsDialog() {
    document.body.innerHTML = `
      <div class="tox-dialog"><div class="tox-dialog__header"><button class="tox-button tox-button--icon" aria-label="Close"></button></div></div>`;
    const handlers = new Map<string, Set<() => void>>();
    const commands = new Map<string, () => void>();
    let config: UrlDialogConfig | undefined;
    const dialogApi = { block: vi.fn(), unblock: vi.fn() };
    const editor = {
      addCommand: (name: string, fn: () => void) => commands.set(name, fn),
      execCommand: vi.fn((name: string) => commands.get(name)?.()),
      fire: (name: string) => {
        for (const handler of handlers.get(name) ?? []) handler();
      },
      on: (name: string, handler: () => void) => {
        handlers.set(name, (handlers.get(name) ?? new Set()).add(handler));
      },
      off: (name: string, handler: () => void) => handlers.get(name)?.delete(handler),
      ui: { registry: { addButton: vi.fn(), addMenuItem: vi.fn() } },
      windowManager: {
        openUrl: (c: UrlDialogConfig) => {
          config = c;
          return dialogApi;
        },
      },
    };
    legacy.tinymce = {
      PluginManager: { add: (_name: string, init: (ed: unknown, url: string) => void) => init(editor, "") },
    };
    Object.assign(legacy.RS, { msg: legacyMsg, withCacheVersion: (url: string) => url });
    loadScript("externalTinymcePlugins/comments/plugin.js");
    editor.execCommand("cmdComments");
    editor.execCommand.mockClear();
    return { editor, dialogApi, config: config as UrlDialogConfig };
  }

  it("holds Cancel, Close and Escape while a save is pending, and releases them when it settles", () => {
    const { editor, dialogApi, config } = openCommentsDialog();
    const close = within(document.body).getByRole("button", { name: "Close" });
    const pressEscape = () => {
      const event = new KeyboardEvent("keydown", { key: "Escape", bubbles: true, cancelable: true });
      close.dispatchEvent(event);
      return event.defaultPrevented;
    };

    editor.fire("comments-save-start");
    expect(dialogApi.block).toHaveBeenCalledTimes(1);
    expect(close).toBeDisabled();
    expect(pressEscape()).toBe(true);
    config.onAction(dialogApi, { name: "cancel" });
    expect(editor.execCommand).not.toHaveBeenCalled();

    editor.fire("comments-save-end");
    expect(dialogApi.unblock).toHaveBeenCalledTimes(1);
    expect(close).toBeEnabled();
    expect(pressEscape()).toBe(false);
    config.onAction(dialogApi, { name: "cancel" });
    expect(editor.execCommand).toHaveBeenCalledWith("cmdConfirmCancel");
  });
});

describe("document view comment editor", () => {
  const saveButton = () =>
    within(document.body).getByRole("button", { name: legacyMsg("legacyjs.workspace.coreEditor.saveButton") });

  beforeEach(() => {
    document.body.innerHTML = `<div id="comment-editor"><textarea id="commentText"></textarea></div>`;
    legacy.createURL = (url: string) => url;
    Object.assign(legacy.RS, {
      msg: legacyMsg,
      switchToBootstrapButton: () => {},
      switchToJQueryUIButton: () => {},
      ajaxFailed: vi.fn(),
    });
    fakeJQueryUiDialog();
    loadScript("pages/coreEditor.js");
    runNow(() => legacy.initCommentDialog());
  });

  const commentEditor = () => $("#comment-editor") as JQuery & { dialog(action: string): unknown };

  function openFor(commentId: string, text: string) {
    commentEditor().data("id", commentId).data("fieldId", "11");
    commentEditor().dialog("open");
    $("#commentText").val(text);
  }

  it("ignores a second Save while the first is in flight and closes on success", () => {
    openFor("1", "A reply");

    saveButton().click();
    saveButton().click();
    only("POST", "/workspace/editor/structuredDocument/addComment").deferred.resolve({ data: 1 });

    expect(commentEditor().dialog("isOpen")).toBe(false);
  });

  it("a late Save response leaves the editor reopened for another comment open, with its text", () => {
    openFor("1", "Reply to A");
    saveButton().click();
    commentEditor().dialog("close");
    openFor("2", "Reply to B");
    expect(saveButton()).toBeEnabled();

    only("POST", "addComment").deferred.resolve({ data: 1 });

    expect(commentEditor().dialog("isOpen")).toBe(true);
    expect(within(document.body).getByRole("textbox")).toHaveValue("Reply to B");
    expect(saveButton()).toBeEnabled();
    saveButton().click();
    expect(requests.filter((r) => r.url.includes("addComment")).map((r) => r.data)).toEqual([
      { fieldId: "11", commentId: "1", comment: "Reply to A" },
      { fieldId: "11", commentId: "2", comment: "Reply to B" },
    ]);
  });

  it("the comment is read-only while saving and editable again after a failure", () => {
    openFor("1", "A reply");
    const commentText = within(document.body).getByRole("textbox");

    saveButton().click();
    expect(commentText).toHaveAttribute("readonly");

    only("POST", "addComment").deferred.reject();
    expect(commentText).not.toHaveAttribute("readonly");
    expect(saveButton()).toBeEnabled();

    saveButton().click();
    expect(commentText).toHaveAttribute("readonly");
    expect(count("POST", "addComment")).toBe(2);
  });

  it("a fresh opening is editable while an earlier opening's Save is pending", () => {
    openFor("1", "Reply to A");
    saveButton().click();
    commentEditor().dialog("close");
    openFor("2", "Reply to B");

    const commentText = within(document.body).getByRole("textbox");
    expect(commentText).not.toHaveAttribute("readonly");
    only("POST", "addComment").deferred.reject();
    expect(commentText).not.toHaveAttribute("readonly");
  });
});

describe("equation dialog", () => {
  it("mathjax insert fetches the template before writing", () => {
    document.body.innerHTML = `
      <input id="latex" value="x^2" />
      <div id="preview"><svg width="2ex" height="1ex"></svg></div>`;
    $("#preview").data("equation", "x^2");
    loadScript("externalTinymcePlugins/mathjax/main.js");
    const ed = dialogEditor();
    legacy.mathjaxDialog.init(ed);

    legacy.mathjaxDialog.insert(ed);

    only("GET", "/fieldTemplates/ajax/equationLink");
    expect(count("POST", "/svg")).toBe(0);
    legacy.mathjaxDialog.insert(ed);
    expect(count("GET", "equationLink")).toBe(1);

    only("GET", "equationLink").deferred.resolve("<img/>");
    only("POST", "/svg").deferred.resolve(7);

    expect(ed.execCommand).toHaveBeenCalledTimes(1);
    expect(ed.windowManager.close).toHaveBeenCalledTimes(1);
    expect($.ajaxSettings.async).toBe(true);
  });

  it("locks the equation controls while inserting and inserts the size that was saved", () => {
    document.body.innerHTML = `
      <textarea id="latex">x^2</textarea>
      <button id="previewBtn">Parse</button><button id="zoomInBtn">Zoom +</button><button id="zoomOutBtn">Zoom -</button>
      <div id="preview"><svg width="2ex" height="1ex"></svg></div>`;
    $("#preview").data("equation", "x^2");
    loadScript("externalTinymcePlugins/mathjax/main.js");
    const ed = dialogEditor();
    legacy.mathjaxDialog.init(ed);
    const zoomIn = within(document.body).getByRole("button", { name: "Zoom +" });

    legacy.mathjaxDialog.insert(ed);
    expect(within(document.body).getByRole("textbox")).toHaveAttribute("readonly");
    expect(zoomIn).toBeDisabled();
    only("GET", "equationLink").deferred.reject();
    expect(within(document.body).getByRole("textbox")).not.toHaveAttribute("readonly");
    expect(zoomIn).toBeEnabled();

    legacy.mathjaxDialog.insert(ed);
    $("#preview svg").attr("width", "3ex");
    requests.filter((r) => r.url.includes("equationLink"))[1].deferred.resolve("<img/>");
    only("POST", "/svg").deferred.resolve(7);

    expect(legacy.Mustache.render).toHaveBeenCalledWith("<img/>", expect.objectContaining({ svgWidth: "2ex" }));
  });
});

describe("snippet dialog", () => {
  it("keeps the snippet name read-only while creating and editable again after a failure", () => {
    document.body.innerHTML = `<input id="snippet_name" /><div id="snippet_content"></div>`;
    legacy.tinymce = { activeEditor: { selection: { getContent: () => "<p>selected</p>" } } };
    loadScript("externalTinymcePlugins/snip/main.js");
    legacy.snippetDialog.init();
    const name = within(document.body).getByRole("textbox");
    $(name).val("my snippet");

    legacy.snippetDialog.saveSnippet(dialogEditor());
    expect(name).toHaveAttribute("readonly");
    only("POST", "/snippet/create").deferred.reject();
    expect(name).not.toHaveAttribute("readonly");
  });
});

describe("calculation table dialog", () => {
  it("makes the table read-only while inserting and editable again after a failure", () => {
    document.body.innerHTML = `
      <a id="addColumnLink" href="#">Add column</a><div id="hotTableDiv"></div><a id="addRowLink" href="#">Add row</a>`;
    const hot = {
      addHook: vi.fn(),
      render: vi.fn(),
      alter: vi.fn(),
      deselectCell: vi.fn(),
      updateSettings: vi.fn(),
      getData: () => [[1]],
      getColHeader: () => ["A"],
      getRowHeader: () => 1,
      plugin: { helper: { cellValue: () => 1 } },
    };
    legacy.Handsontable = vi.fn(function () {
      return hot;
    });
    Object.assign(legacy.tinymceDialogUtils, { resizeDialogToContent: vi.fn() });
    loadScript("externalTinymcePlugins/handsontable/main.js");
    const ed = dialogEditor();
    legacy.hotDialog.init(ed);

    legacy.hotDialog.insert(ed);
    expect(hot.updateSettings).toHaveBeenLastCalledWith({ readOnly: true, contextMenu: false });
    within(document.body).getByRole("link", { name: "Add row" }).click();
    expect(hot.alter).not.toHaveBeenCalled();

    only("GET", "/fieldTemplates/ajax/calcTableLink").deferred.reject();
    expect(hot.updateSettings).toHaveBeenLastCalledWith(expect.objectContaining({ readOnly: false }));
    within(document.body).getByRole("link", { name: "Add row" }).click();
    expect(hot.alter).toHaveBeenCalledWith("insert_row");
  });
});

describe("sketch dialog", () => {
  function setUpSketch() {
    document.body.innerHTML = `
      <div id="image-editorSketch"></div>
      <span class="sketchId"></span>
      <span class="typeSketch" data-type="sketchType"></span>`;
    const context = new Proxy({} as Record<string, ReturnType<typeof vi.fn>>, {
      get: (target, key: string) => {
        target[key] ??= vi.fn(() => "saved");
        return target[key];
      },
    });
    legacy.Zwibbler = { addButton: vi.fn(), create: vi.fn(() => context) };
    loadScript("externalTinymcePlugins/sketch/js/main.js");
    const sketch = document.createElement("img");
    sketch.className = "sketch";
    sketch.id = "42";
    return { ed: dialogEditor(sketch), context };
  }

  it("sketch does not create the canvas when annotations fail to load", () => {
    const { ed } = setUpSketch();

    legacy.sketchDialog.init(ed);
    only("GET", "/image/ajax/loadSketchImageAnnotations").deferred.reject();

    expect(legacy.Zwibbler.create).not.toHaveBeenCalled();
    expect(legacy.tinymceDialogUtils.showErrorAlert).toHaveBeenCalledWith(
      "legacyjs.tinymce.sketch.loadAnnotationsFailed",
    );
    expect(() => legacy.sketchDialog.insert(ed)).not.toThrow();
    expect(count("GET", "/fieldTemplates/ajax/sketchLink")).toBe(0);
  });

  it("insert is a no-op before init finishes", () => {
    const { ed, context } = setUpSketch();

    legacy.sketchDialog.init(ed);
    expect(() => legacy.sketchDialog.insert(ed)).not.toThrow();
    expect(count("GET", "/fieldTemplates/ajax/sketchLink")).toBe(0);

    only("GET", "loadSketchImageAnnotations").deferred.resolve({ data: "annotations" });

    expect(legacy.Zwibbler.create).toHaveBeenCalledTimes(1);
    expect(context.load).toHaveBeenCalledWith("zwibbler3", "annotations");
    legacy.sketchDialog.insert(ed);
    expect(count("GET", "/fieldTemplates/ajax/sketchLink")).toBe(1);
  });
});

describe("RS.submitIconUpload", () => {
  type FakeXhr = {
    async?: boolean;
    status: number;
    response: string;
    listeners: Record<string, (this: FakeXhr) => void>;
  };
  let xhrs: Array<FakeXhr>;

  beforeEach(() => {
    document.body.innerHTML = `<div id="imagePreview"></div><div id="msgAreaImage"></div>`;
    loadScript("global.js");
    legacy.RS.msg = legacyMsg;
    legacy.AppContext_Glbal = "";
    xhrs = [];
    vi.stubGlobal(
      "XMLHttpRequest",
      class {
        listeners: FakeXhr["listeners"] = {};
        status = 0;
        response = "";
        async?: boolean;
        open(_method: string, _url: string, async?: boolean) {
          this.async = async;
        }
        setRequestHeader() {}
        addEventListener(type: string, listener: (this: FakeXhr) => void) {
          this.listeners[type] = listener;
        }
        send() {
          xhrs.push(this as unknown as FakeXhr);
        }
      },
    );
  });

  function respond(status: number, response: string) {
    expect(xhrs).toHaveLength(1);
    const xhr = xhrs[0];
    expect(xhr.async).toBe(true);
    xhr.status = status;
    xhr.response = response;
    xhr.listeners.load.call(xhr);
  }

  function upload(extra: Record<string, unknown> = {}) {
    const cfg = {
      fileBlob: new File(["png"], "icon.png", { type: "image/png" }),
      postParamName: "filex",
      postURL: "/upload",
      onloadSuccess: vi.fn(),
      onComplete: vi.fn(),
      ...extra,
    };
    legacy.RS.submitIconUpload(cfg);
    return cfg;
  }

  const requireIconId = (json: { data?: unknown } | null) => json !== null && json.data != null;

  it("submitIconUpload reports failure on a 500 and calls onComplete", () => {
    const cfg = upload();
    respond(500, "");

    expect(cfg.onloadSuccess).not.toHaveBeenCalled();
    expect(document.getElementById("msgAreaImage")).toHaveTextContent(
      "The image could not be uploaded. Please try again.",
    );
    expect(cfg.onComplete).toHaveBeenCalledTimes(1);
    expect(cfg.onComplete).toHaveBeenCalledWith(false);
  });

  it("invalid input calls onComplete(false) and a valid retry then succeeds", () => {
    const invalid = upload({ fileBlob: new File(["txt"], "notes.txt", { type: "text/plain" }) });
    expect(xhrs).toHaveLength(0);
    expect(invalid.onComplete).toHaveBeenCalledTimes(1);
    expect(invalid.onComplete).toHaveBeenCalledWith(false);

    const retry = upload({ validateResponse: requireIconId });
    respond(200, '{"data": 9}');

    expect(retry.onloadSuccess).toHaveBeenCalledWith({ data: 9 });
    expect(retry.onComplete).toHaveBeenCalledTimes(1);
    expect(retry.onComplete).toHaveBeenCalledWith(true);
  });

  it("an empty 200 body is success for the profile upload", () => {
    const cfg = upload();
    respond(200, "");

    expect(cfg.onloadSuccess).toHaveBeenCalledWith(null);
    expect(cfg.onComplete).toHaveBeenCalledTimes(1);
    expect(cfg.onComplete).toHaveBeenCalledWith(true);
  });

  it("form upload with a 200 and malformed JSON fails", () => {
    const cfg = upload({ validateResponse: requireIconId });
    respond(200, "<html>");

    expect(cfg.onloadSuccess).not.toHaveBeenCalled();
    expect(cfg.onComplete).toHaveBeenCalledTimes(1);
    expect(cfg.onComplete).toHaveBeenCalledWith(false);
  });

  describe("profile Upload button", () => {
    const uploadButton = () =>
      within(document.body).getByRole("button", { name: legacyMsg("legacyjs.userForm.upload") });
    let activeTab: number;

    beforeEach(() => {
      document.body.insertAdjacentHTML(
        "beforeend",
        `<div id="uploadImageDialog">
          <input type="file" id="fileChooser" />
          <canvas id="profileImageVideoCanvas"></canvas>
        </div>`,
      );
      activeTab = 0;
      Object.defineProperty($.fn, "tabs", { configurable: true, writable: true, value: () => activeTab });
      fakeJQueryUiDialog();
      loadScript("pages/userform.js");
      runNow(() => legacy.initUploadImageDialog());
    });

    function chooseFile() {
      Object.defineProperty(document.getElementById("fileChooser"), "files", {
        configurable: true,
        value: [new File(["png"], "me.png", { type: "image/png" })],
      });
    }

    function takePhoto(toBlob: (callback: BlobCallback) => void) {
      activeTab = 1;
      legacy.photoSnapped = true;
      (document.getElementById("profileImageVideoCanvas") as HTMLCanvasElement).toBlob = toBlob;
    }

    it("a double click sends one upload", () => {
      chooseFile();

      uploadButton().click();
      uploadButton().click();

      expect(xhrs).toHaveLength(1);
      expect(uploadButton()).toBeDisabled();
    });

    it("a failed upload re-enables the button and a retry uploads again", () => {
      chooseFile();
      uploadButton().click();
      respond(500, "");

      expect(uploadButton()).toBeEnabled();
      uploadButton().click();
      expect(xhrs).toHaveLength(2);
    });

    it("a double click before the camera image is ready captures it once", () => {
      const toBlob = vi.fn();
      takePhoto(toBlob);

      uploadButton().click();
      uploadButton().click();

      expect(toBlob).toHaveBeenCalledTimes(1);
    });

    it("an empty camera capture is refused and re-enables the button", () => {
      takePhoto((callback) => callback(null));

      uploadButton().click();

      expect(xhrs).toHaveLength(0);
      expect(document.getElementById("msgAreaImage")).toHaveTextContent(
        legacyMsg("legacyjs.core.upload.nothingSelected"),
      );
      expect(uploadButton()).toBeEnabled();
    });

    it("the dialog stays open while an upload is pending and can close after a failure", () => {
      const uploadDialog = $("#uploadImageDialog") as JQuery & { dialog(action: string): unknown };
      uploadDialog.dialog("open");
      chooseFile();

      uploadButton().click();
      uploadDialog.dialog("close");
      expect(uploadDialog.dialog("isOpen")).toBe(true);
      expect(within(document.body).getByRole("button", { name: legacyMsg("legacyjs.common.cancel") })).toBeDisabled();

      respond(500, "");
      uploadDialog.dialog("close");
      expect(uploadDialog.dialog("isOpen")).toBe(false);
    });
  });

  it("form upload with a 200 and {data:null} fails validation", () => {
    const cfg = upload({ validateResponse: requireIconId });
    respond(200, '{"data": null}');

    expect(cfg.onloadSuccess).not.toHaveBeenCalled();
    expect(document.getElementById("msgAreaImage")).toHaveTextContent(
      "The image could not be uploaded. Please try again.",
    );
    expect(cfg.onComplete).toHaveBeenCalledTimes(1);
    expect(cfg.onComplete).toHaveBeenCalledWith(false);
  });
});

describe("form editor lock release", () => {
  let sendBeacon: ReturnType<typeof vi.fn<(url: string, body: URLSearchParams) => boolean>>;

  function setUpForm(recordId: string, lockedFormId: string) {
    document.body.innerHTML = `<input id="tmp_tag" value="" />`;
    legacy.recordId = recordId;
    legacy.lockedFormId = lockedFormId;
    legacy.wasAutosaved = false;
    legacy.createURL = vi.fn((url: string) => url);
    sendBeacon = vi.fn((_url: string, _body: URLSearchParams) => true);
    Object.defineProperty(navigator, "sendBeacon", { configurable: true, value: sendBeacon });
    loadScript("pages/workspace/editor/form.js");
    legacy.initFormLockRelease();
  }

  function unlockedIds() {
    return sendBeacon.mock.calls.map(([url, body]) => {
      expect(url).toBe("/workspace/editor/form/unlockform");
      return body.get("id");
    });
  }

  function saveSucceeds() {
    legacy.saveForm();
    only("POST", "/workspace/editor/form/ajax/savetag").deferred.resolve({ data: true });
    only("POST", "/workspace/editor/form/ajax/saveForm").deferred.resolve({ data: Number(legacy.recordId) });
  }

  it("pagehide sends one unlock with lockedFormId", () => {
    setUpForm("200", "100");

    window.dispatchEvent(new Event("pagehide"));

    expect(unlockedIds()).toEqual(["100"]);
  });

  it("pagehide twice sends one unlock", () => {
    setUpForm("200", "100");

    window.dispatchEvent(new Event("pagehide"));
    window.dispatchEvent(new Event("pagehide"));

    expect(unlockedIds()).toEqual(["100"]);
  });

  it("falls back to a keepalive fetch when the beacon is refused", () => {
    setUpForm("200", "100");
    sendBeacon.mockReturnValue(false);
    const fetchSpy = vi.fn(() => Promise.resolve(new Response()));
    vi.stubGlobal("fetch", fetchSpy);

    window.dispatchEvent(new Event("pagehide"));

    expect(fetchSpy).toHaveBeenCalledTimes(1);
    expect(fetchSpy).toHaveBeenCalledWith(
      "/workspace/editor/form/unlockform",
      expect.objectContaining({ method: "POST", keepalive: true, credentials: "same-origin" }),
    );
  });

  // the server releases nothing on save, so the page's one unlock is the only release
  it("successful save of a NEW form then pagehide sends one unlock", () => {
    setUpForm("100", "100");

    saveSucceeds();
    window.dispatchEvent(new Event("pagehide"));

    expect(unlockedIds()).toEqual(["100"]);
  });

  it("successful save of a published form's copy then pagehide sends one unlock with the published id", () => {
    setUpForm("200", "100");

    saveSucceeds();
    window.dispatchEvent(new Event("pagehide"));

    expect(unlockedIds()).toEqual(["100"]);
  });

  it("reorder Done on a published form's copy reloads the editor on the published id", () => {
    onTestFinished(silenceConsole(["error"], ["Not implemented: navigation"]));
    setUpForm("200", "100");
    document.body.innerHTML = `
      <div id="reorderFieldsDialog"><table id="reorderFieldTable"></table></div>
      <div class="field" id="field_7"><span>Name</span></div>`;
    Object.assign(legacy.RS, { msg: legacyMsg, confirm: vi.fn(), escapeHtml: (text: string) => text });
    fakeJQueryUiDialog();

    legacy.changeOrder();
    within(document.body)
      .getByRole("button", { name: legacyMsg("legacyjs.workspace.form.doneButton") })
      .click();
    only("POST", "/workspace/editor/form/reorderFields").deferred.resolve({ data: true });

    expect(legacy.createURL).toHaveBeenLastCalledWith("/workspace/editor/form/edit/100");
  });

  it("registers nothing when the page holds no lock", () => {
    setUpForm("200", "");

    window.dispatchEvent(new Event("pagehide"));

    expect(sendBeacon).not.toHaveBeenCalled();
  });
});
