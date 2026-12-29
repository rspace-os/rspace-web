import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { runInNewContext } from "node:vm";
import { describe, expect, it, vi } from "vitest";

const __dirname = dirname(fileURLToPath(import.meta.url));
const SCRIPTS_ROOT = resolve(__dirname, "../../../../scripts");
const CONFIG_URL = "/scripts/externalTinymcePlugins/toolbar/config.json";
const withCacheVersion = (url: string) => `${url}?v=2.30.0`;

function readScript(relativePath: string) {
  return readFileSync(resolve(SCRIPTS_ROOT, relativePath), "utf8");
}

function loadToolbar(savedToolbar: Record<string, string> | null) {
  const config = JSON.parse(readScript("externalTinymcePlugins/toolbar/config.json"));
  const toolbarRequest = {
    // biome-ignore lint/suspicious/noThenProperty: stands in for the jQuery request the script chains on
    then(onLoad: (json: unknown) => unknown) {
      const toolbar = onLoad(config);
      return {
        done(callback: (response: unknown) => void) {
          callback(toolbar);
        },
      };
    },
  };
  const pendingRequest = { done: () => pendingRequest, fail: () => pendingRequest, always: () => pendingRequest };
  const localStorage = {
    getItem: () => (savedToolbar ? JSON.stringify(savedToolbar) : null),
    setItem: vi.fn(),
  };
  const getJSON = vi.fn(() => toolbarRequest);
  const sandbox: Record<string, unknown> = {
    $: {
      Deferred: () => ({ promise: () => ({}) }),
      get: () => ({}),
      getJSON,
      when: () => pendingRequest,
    },
    console: { log: vi.fn() },
    localStorage,
    Promise,
    recordId: 1,
    RS: { msg: (key: string) => key, withCacheVersion },
    tinymce: { PluginManager: { add: () => {} } },
    window: {},
  };

  runInNewContext(readScript("pages/workspace/editor/tinymce5_configuration.js"), sandbox);
  (sandbox.initTinyMCE as (selector: string) => unknown)("field-id");
  const tinymcesetup = sandbox.tinymcesetup as { toolbar: Array<string>; setup: (editor: unknown) => void };
  return { toolbar: tinymcesetup.toolbar, setup: tinymcesetup.setup, localStorage, getJSON };
}

function loadCustomiser() {
  const getJSON = vi.fn(() => ({}));
  const $ = Object.assign((onReady: () => void) => onReady(), {
    getJSON,
    when: () => ({ done: () => {} }),
  });
  runInNewContext(readScript("externalTinymcePlugins/toolbar/scripts/index.js"), {
    $,
    parent: { RS: { withCacheVersion }, tinymce: { activeEditor: { on: () => {} } } },
  });
  return { getJSON };
}

describe("legacy TinyMCE toolbar configuration", () => {
  it("shows TinyMCE's line height button in the default toolbar", () => {
    const config = JSON.parse(readScript("externalTinymcePlugins/toolbar/config.json"));

    expect(config.default[0].split(/[\s|]+/)).toContain("lineheight");
  });

  it("asks for this release's toolbar configuration, so a cached one from before an upgrade isn't used", () => {
    expect(loadToolbar(null).getJSON).toHaveBeenCalledWith(withCacheVersion(CONFIG_URL));
    expect(loadCustomiser().getJSON).toHaveBeenCalledWith(withCacheVersion(CONFIG_URL));
  });

  it("renames the old line height button in a saved toolbar and stores the rename", () => {
    const { toolbar, localStorage } = loadToolbar({ 0: "bold | lineheightselect", 1: "table" });

    expect(toolbar).toEqual(["bold | lineheight", "table"]);
    expect(localStorage.setItem).toHaveBeenCalledWith(
      "custom_toolbar",
      JSON.stringify({ 0: "bold | lineheight", 1: "table" }),
    );
  });

  it("sets the chosen line height on every selected block, even where it is already set", () => {
    const commands: Record<string, (ui: boolean, value: string) => void> = {};
    const editor = {
      on: () => {},
      addCommand: (name: string, command: (ui: boolean, value: string) => void) => {
        commands[name] = command;
      },
      formatter: { apply: vi.fn(), toggle: vi.fn() },
      nodeChanged: vi.fn(),
    };
    loadToolbar(null).setup(editor);

    commands.LineHeight(false, "30px");

    expect(editor.formatter.apply).toHaveBeenCalledWith("lineheight", { value: "30px" });
    expect(editor.formatter.toggle).not.toHaveBeenCalled();
  });
});
