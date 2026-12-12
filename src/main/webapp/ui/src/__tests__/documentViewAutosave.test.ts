import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { describe, expect, it, vi } from "vitest";

type AutosavedField = { id: number; fieldData: string };

/**
 * A jQuery stand-in for the document page's ready handler: `#field_<id>` elements report the
 * given field types, `html` and `val` writes are recorded per selector, and every other method chains.
 */
function fakeJquery(fieldTypes: Record<string, string>, autosaved: Array<AutosavedField>) {
  const writes: Array<[selector: string, method: string, value: unknown]> = [];
  let ready: () => void = () => {};
  const select = (selector: string): object =>
    new Proxy(
      {},
      {
        get: (_, property) => {
          if (property === "length") return 0;
          if (property === "find") return (child: string) => select(`${selector} ${child}`);
          if (property === "ready")
            return (callback: () => void) => {
              ready = callback;
            };
          if (property === "attr") return (name: string) => (name === "name" ? fieldTypes[selector] : undefined);
          if (property === "html" || property === "val")
            return (...args: Array<unknown>) => {
              if (args.length > 0) writes.push([selector, property, args[0]]);
              return select(selector);
            };
          return () => select(selector);
        },
      },
    );
  const $ = Object.assign((target: unknown) => select(typeof target === "string" ? target : "document"), {
    each: <T>(items: Array<T>, callback: (index: number, item: T) => void) => {
      items.forEach((item, index) => {
        callback(index, item);
      });
    },
    get: vi.fn((_url: string, _data: object, callback: (result: Array<AutosavedField>) => void) => {
      callback(autosaved);
    }),
  });
  return { $, writes, runReady: () => ready() };
}

/** Runs the document page's ready handler for a user who cannot edit, so no TinyMCE script was loaded. */
function openDocumentWithoutEditor(autosaved: Array<AutosavedField>) {
  const jquery = fakeJquery({ "#field_5": "date" }, autosaved);
  const stub = () => vi.fn();
  const globals = {
    $: jquery.$,
    document: new EventTarget(),
    window: { addEventListener: stub(), matchMedia: () => ({ matches: false }) },
    editable: "CANNOT_EDIT_NO_PERMISSION",
    hasAutosave: "true",
    recordId: 1,
    recordName: "doc",
    globalId: "SD1",
    versionNumber: 1,
    recordTags: "",
    isSigned: false,
    isWitnessed: false,
    isEditable: false,
    RS: { msg: stub(), unescape: (name: string) => name, trackEvent: stub(), pollRegistry: { register: stub() } },
    Mustache: { render: stub() },
    createURL: (url: string) => url,
    initCommentDialog: stub(),
    initCommentViewDialog: stub(),
    initSignDialog: stub(),
    initWitnessDialog: stub(),
    showCommunicationUpdates: stub(),
    initAttachmentButton: stub(),
    displayStatus: stub(),
    initTagMetaData: stub(),
    setUpViewModeInfo: stub(),
    addOnClickToTagsForViewMode: stub(),
    initUseTemplateDlg: stub(),
    initDragDropAreaHandling: stub(),
  };
  const source = readFileSync(resolve(__dirname, "../../../scripts/pages/workspace/editor/documentView.js"), "utf8");
  runInNewContext(source, globals);
  jquery.runReady();
  return jquery;
}

describe("autosaved document opened by a user who cannot edit", () => {
  it("shows the autosaved value in the field", () => {
    const { $, writes } = openDocumentWithoutEditor([{ id: 5, fieldData: "2026-12-11" }]);

    expect($.get).toHaveBeenCalledTimes(1);
    expect(writes).toContainEqual(["#plainText_5", "html", "2026-12-11"]);
    expect(writes).toContainEqual(["#field_5 input[name='dateField_5']", "val", "2026-12-11"]);
  });
});
