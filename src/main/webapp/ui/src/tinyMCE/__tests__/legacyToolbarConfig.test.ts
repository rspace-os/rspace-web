import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { runInNewContext } from "node:vm";
import { describe, expect, it, vi } from "vitest";

const __dirname = dirname(fileURLToPath(import.meta.url));
const SCRIPTS_ROOT = resolve(__dirname, "../../../../scripts");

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
  const sandbox: Record<string, unknown> = {
    $: {
      Deferred: () => ({ promise: () => ({}) }),
      get: () => ({}),
      getJSON: () => toolbarRequest,
      when: () => pendingRequest,
    },
    console: { log: vi.fn() },
    localStorage,
    Promise,
    recordId: 1,
    RS: { msg: (key: string) => key },
    tinymce: { PluginManager: { add: () => {} } },
    window: {},
  };

  runInNewContext(readScript("pages/workspace/editor/tinymce5_configuration.js"), sandbox);
  (sandbox.initTinyMCE as (selector: string) => unknown)("field-id");
  return { toolbar: (sandbox.tinymcesetup as { toolbar: Array<string> }).toolbar, localStorage };
}

describe("legacy TinyMCE toolbar configuration", () => {
  it("shows TinyMCE's line height button in the default toolbar", () => {
    const { toolbar } = loadToolbar(null);

    expect(toolbar[0].split(/[\s|]+/)).toContain("lineheight");
  });

  it("renames the old line height button in a saved toolbar and stores the rename", () => {
    const { toolbar, localStorage } = loadToolbar({ 0: "bold | lineheightselect", 1: "table" });

    expect(toolbar).toEqual(["bold | lineheight", "table"]);
    expect(localStorage.setItem).toHaveBeenCalledWith(
      "custom_toolbar",
      JSON.stringify({ 0: "bold | lineheight", 1: "table" }),
    );
  });
});
