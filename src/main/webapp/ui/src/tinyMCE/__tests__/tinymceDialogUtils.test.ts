import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { runInNewContext } from "node:vm";
import { describe, expect, it, vi } from "vitest";

const __dirname = dirname(fileURLToPath(import.meta.url));
const SCRIPTS = resolve(__dirname, "../../../../scripts");
const UTILS_SOURCE = readFileSync(resolve(SCRIPTS, "tinymceDialogUtils.js"), "utf8");
const DILUTION_CALC_SOURCE = readFileSync(resolve(SCRIPTS, "externalTinymcePlugins/tools/js/dilutionCalc.js"), "utf8");

type Handler = () => void;
type PagehideListener = (event: { persisted: boolean }) => void;

/** Stores listeners per event name with TinyMCE's `on`/`off(name, fn)` semantics. */
function fakeEditor() {
  const listeners = new Map<string, Handler[]>();
  return {
    on(name: string, fn: Handler) {
      listeners.set(name, [...(listeners.get(name) ?? []), fn]);
    },
    off(name: string, fn: Handler) {
      listeners.set(
        name,
        (listeners.get(name) ?? []).filter((listener) => listener !== fn),
      );
    },
    fire(name: string) {
      for (const listener of [...(listeners.get(name) ?? [])]) listener();
    },
    count(name: string) {
      return (listeners.get(name) ?? []).length;
    },
  };
}

type OnEditorEvent = (name: string, fn: Handler) => unknown;

/** The parent page's realm; the handler registry must come from its `Object`. */
function parentWith(activeEditor: unknown) {
  return { tinymce: { activeEditor }, Object: { create: vi.fn(() => Object.create(null) as object) } };
}

/** Evaluates `source` in a fresh realm, as each dialog open does in its own iframe. */
function loadInDialogRealm(source: string, parent: unknown) {
  const pagehideListeners: PagehideListener[] = [];
  const window = {
    addEventListener: (type: string, fn: PagehideListener) => {
      if (type === "pagehide") pagehideListeners.push(fn);
    },
  };
  const $ = () => ({ ready: (fn: Handler) => fn(), on: () => {} });
  const sandbox: Record<string, unknown> = { parent, window, document: {}, $ };
  runInNewContext(source, sandbox);
  return {
    sandbox,
    hide: (persisted = false) => {
      for (const listener of pagehideListeners) listener({ persisted });
    },
  };
}

function openDialog(parent: unknown) {
  const { sandbox, hide } = loadInDialogRealm(UTILS_SOURCE, parent);
  const utils = sandbox.tinymceDialogUtils as { onEditorEvent: OnEditorEvent };
  return {
    onEditorEvent: (name: string, fn: Handler) => utils.onEditorEvent(name, fn),
    hide,
  };
}

describe("tinymceDialogUtils.onEditorEvent", () => {
  it("reopening a dialog replaces only its own handler", () => {
    const editor = fakeEditor();
    const parent = parentWith(editor);
    const independent = vi.fn();
    editor.on("comments-insert", independent);
    const dialogCallbacks = Array.from({ length: 5 }, () => vi.fn());

    for (const callback of dialogCallbacks) {
      openDialog(parent).onEditorEvent("comments-insert", callback);
    }
    editor.fire("comments-insert");

    expect(independent).toHaveBeenCalledTimes(1);
    expect(dialogCallbacks.at(-1)).toHaveBeenCalledTimes(1);
    for (const stale of dialogCallbacks.slice(0, -1)) {
      expect(stale).not.toHaveBeenCalled();
    }
    expect(editor.count("comments-insert")).toBe(2);
  });

  it("pagehide removes the handler and a later stale pagehide does not remove the new one", () => {
    const editor = fakeEditor();
    const parent = parentWith(editor);
    const first = openDialog(parent);
    const firstCallback = vi.fn();
    first.onEditorEvent("github-insert", firstCallback);

    first.hide();
    editor.fire("github-insert");
    expect(firstCallback).not.toHaveBeenCalled();
    expect(editor.count("github-insert")).toBe(0);

    const second = openDialog(parent);
    const secondCallback = vi.fn();
    second.onEditorEvent("github-insert", secondCallback);
    const third = openDialog(parent);
    const thirdCallback = vi.fn();
    third.onEditorEvent("github-insert", thirdCallback);
    second.hide();
    editor.fire("github-insert");

    expect(secondCallback).not.toHaveBeenCalled();
    expect(thirdCallback).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["the shared helper", UTILS_SOURCE, "comments-insert"],
    ["the dilution calculator's local copy", DILUTION_CALC_SOURCE, "dilution-calc-insert"],
  ])("%s keeps the handler on a pagehide into the back/forward cache", (_, source, eventName) => {
    const editor = fakeEditor();
    const dialog = loadInDialogRealm(source, parentWith(editor));
    if (source === UTILS_SOURCE) {
      (dialog.sandbox.tinymceDialogUtils as { onEditorEvent: OnEditorEvent }).onEditorEvent(eventName, vi.fn());
    }

    dialog.hide(true);
    expect(editor.count(eventName)).toBe(1);

    dialog.hide();
    expect(editor.count(eventName)).toBe(0);
  });

  it("keeps the handler registry in the parent realm", () => {
    const editor = fakeEditor();
    const parent = parentWith(editor);

    openDialog(parent).onEditorEvent("comments-insert", vi.fn());
    openDialog(parent).onEditorEvent("snip-insert", vi.fn());

    expect(parent.Object.create).toHaveBeenCalledOnce();
    expect(parent.Object.create).toHaveBeenCalledWith(null);
    expect((editor as unknown as { __rsDialogHandlers: unknown }).__rsDialogHandlers).toBe(
      parent.Object.create.mock.results[0]?.value,
    );
  });

  it("the dilution calculator's local copy also replaces its own handler", () => {
    const editor = fakeEditor();
    const parent = parentWith(editor);

    for (let i = 0; i < 3; i++) loadInDialogRealm(DILUTION_CALC_SOURCE, parent);

    expect(editor.count("dilution-calc-insert")).toBe(1);
    expect(parent.Object.create).toHaveBeenCalledOnce();
  });

  it.each([
    ["no parent.tinymce", {}],
    ["no active editor", { tinymce: {} }],
  ])("%s: returns null and registers nothing", (_, parent) => {
    const dialog = openDialog(parent);
    expect(dialog.onEditorEvent("protocols-import", vi.fn())).toBeNull();
  });
});
