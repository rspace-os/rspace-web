import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { runInNewContext } from "node:vm";
import { describe, expect, it, vi } from "vitest";

const __dirname = dirname(fileURLToPath(import.meta.url));
const SCRIPTS_ROOT = resolve(__dirname, "../../../../scripts");
const CONFIGURATION = "pages/workspace/editor/tinymce5_configuration.js";
const STILL_LOADING = "legacyjs.tinymce.cloudStorage.stillLoading";
const DROPBOX_FAILURE =
  "Unable to contact Dropbox. Please try again later or ensure that your network connection is active and reload the page.";

function evaluateScript(relativePath: string, sandbox: Record<string, unknown>) {
  runInNewContext(readFileSync(resolve(SCRIPTS_ROOT, relativePath), "utf8"), sandbox);
}

type State = "pending" | "resolved" | "rejected";

/** The subset of a jQuery deferred that the legacy editor scripts use. */
type FakeRequest = {
  state: () => State;
  done: (callback: (...args: Array<unknown>) => void) => FakeRequest;
  fail: (callback: () => void) => FakeRequest;
  always: (callback: () => void) => FakeRequest;
  promise: () => FakeRequest;
  resolve: (...args: Array<unknown>) => FakeRequest;
  reject: () => FakeRequest;
};

function fakeRequest(): FakeRequest {
  let state: State = "pending";
  let resolvedWith: Array<unknown> = [];
  const doneCallbacks: Array<(...args: Array<unknown>) => void> = [];
  const failCallbacks: Array<() => void> = [];
  const request: FakeRequest = {
    state: () => state,
    done(callback) {
      if (state === "resolved") callback(...resolvedWith);
      if (state === "pending") doneCallbacks.push(callback);
      return request;
    },
    fail(callback) {
      if (state === "rejected") callback();
      if (state === "pending") failCallbacks.push(callback);
      return request;
    },
    always(callback) {
      return request.done(callback).fail(callback);
    },
    promise: () => request,
    resolve(...args) {
      if (state !== "pending") return request;
      state = "resolved";
      resolvedWith = args;
      for (const callback of doneCallbacks) callback(...args);
      return request;
    },
    reject() {
      if (state !== "pending") return request;
      state = "rejected";
      for (const callback of failCallbacks) callback();
      return request;
    },
  };
  return request;
}

/** Like `$.when`: resolves when every request resolves, rejects as soon as one rejects. */
function whenAll(...requests: Array<FakeRequest>): FakeRequest {
  const combined = fakeRequest();
  let pending = requests.length;
  for (const request of requests) {
    request.done(() => {
      pending -= 1;
      if (pending === 0) combined.resolve();
    });
    request.fail(() => combined.reject());
  }
  return combined;
}

/**
 * The ownCloud and Nextcloud plugins wait on `$.when(propertiesRequest).then(...)` at start-up;
 * that settings request never settles here. The Google loader combines its two scripts.
 */
function pluginWhen(...requests: Array<FakeRequest>) {
  return requests.length === 1 ? new Promise(() => {}) : whenAll(...requests);
}

function integration(enabled = false, available = false, options: Record<string, boolean> = {}) {
  return { enabled, available, options };
}

function flushMicrotasks() {
  return new Promise((done) => setTimeout(done, 0));
}

function loadEditorConfiguration() {
  const settingsRequest = fakeRequest().resolve(
    [
      {
        "googledrive.app.id": "987654321",
        "googledrive.client.id": "client-id",
        "googledrive.developer.key": "developer-key",
      },
    ],
    [
      {
        data: {
          BOX: integration(),
          CHEMISTRY: integration(),
          CLUSTERMARKET: integration(),
          DROPBOX: integration(true, true, { "dropbox.linking.enabled": true }),
          GALAXY: integration(),
          GITHUB: integration(),
          GOOGLEDRIVE: integration(true, true, { "googledrive.linking.enabled": true }),
          NEXTCLOUD: integration(),
          OMERO: integration(),
          ONEDRIVE: integration(false, false, { "onedrive.linking.enabled": false }),
          OWNCLOUD: integration(),
          PROTOCOLS_IO: integration(),
          PYRAT: integration(),
        },
      },
    ],
    [[]],
  );
  const field = { tinymce: vi.fn() };
  const getScript = vi.fn(() => fakeRequest());
  const $ = Object.assign(() => field, {
    Deferred: fakeRequest,
    get: () => fakeRequest(),
    getJSON: () => fakeRequest().resolve({ default: ["", ""] }),
    getScript,
    when: vi.fn((...requests: Array<unknown>) => (requests.length === 3 ? settingsRequest : fakeRequest())),
  });
  const sandbox: Record<string, unknown> = {
    $,
    apprise: vi.fn(),
    console: { error: vi.fn(), log: vi.fn(), warn: vi.fn() },
    document: { querySelector: () => null },
    localStorage: { getItem: () => null },
    recordId: 1,
    RS: { msg: (key: string) => key },
    tinyMCE: { activeEditor: { on: vi.fn() } },
    tinymce: { PluginManager: { add: () => {} } },
    window: {},
  };

  evaluateScript(CONFIGURATION, sandbox);
  sandbox.ensureTinymceVitePluginsLoaded = () => Promise.resolve();
  return { field, getScript, initTinyMCE: sandbox.initTinyMCE as (selector: string) => unknown };
}

type Command = () => unknown;

function loadPlugin(plugin: string, globals: Record<string, unknown> = {}) {
  const commands = new Map<string, Command>();
  const editor = {
    addCommand: (name: string, command: Command) => commands.set(name, command),
    execCommand: (name: string) => commands.get(name)?.(),
    settings: { box_client_id: "box-client", onedrive_client_id: "onedrive-client", onedrive_redirect: "/redirect" },
    ui: { registry: { addButton: vi.fn(), addMenuItem: vi.fn() } },
  };
  const requests: Array<FakeRequest> = [];
  const getScript = vi.fn(() => {
    const request = fakeRequest();
    requests.push(request);
    return request;
  });
  const apprise = vi.fn();
  const confirm = vi.fn();
  const sandbox: Record<string, unknown> = {
    $: { Deferred: fakeRequest, get: vi.fn(() => fakeRequest()), getScript, when: pluginWhen },
    apprise,
    console: { error: vi.fn(), log: vi.fn(), warn: vi.fn() },
    document: { querySelector: () => null },
    RS: {
      confirm,
      defaultToastDisplayTime: 3000,
      msg: (key: string, ...args: Array<unknown>) => [key, ...args].join(" "),
    },
    tinymce: {
      PluginManager: {
        add: (name: string, init: (pluginEditor: typeof editor, url: string) => void) => {
          if (name === plugin) init(editor, "/plugin");
        },
      },
    },
    ...globals,
  };
  sandbox.window = sandbox;

  evaluateScript(CONFIGURATION, sandbox);
  evaluateScript(`externalTinymcePlugins/${plugin}/plugin.min.js`, sandbox);
  return {
    apprise,
    confirm,
    getScript,
    requests,
    run: (command: string) => commands.get(command)?.(),
    sandbox,
  };
}

describe("cloud storage scripts in the legacy text editor", () => {
  it("creates the editor without waiting for cloud storage scripts", async () => {
    const { field, getScript, initTinyMCE } = loadEditorConfiguration();

    initTinyMCE("field-id");
    await flushMicrotasks();

    expect(getScript).toHaveBeenCalledWith("https://www.dropbox.com/static/api/2/dropins.js");
    expect(getScript).toHaveBeenCalledWith("https://apis.google.com/js/api.js");
    expect(field.tinymce).toHaveBeenCalledTimes(1);
  });

  it("opens the Dropbox chooser synchronously when the SDK is ready", () => {
    const choose = vi.fn();
    const { getScript, run } = loadPlugin("dropbox", { Dropbox: { choose } });

    run("cmdDropbox");

    expect(choose).toHaveBeenCalledTimes(1);
    expect(getScript).not.toHaveBeenCalled();
  });

  it("opens the Box picker synchronously when the SDK is ready", () => {
    const launchPopup = vi.fn();
    function BoxSelect() {
      return { launchPopup, success: vi.fn() };
    }
    const { run } = loadPlugin("box", { BoxSelect });

    run("cmdBox");

    expect(launchPopup).toHaveBeenCalledTimes(1);
  });

  it("opens the OneDrive picker synchronously when the SDK is ready", () => {
    const OneDrive = Object.assign(() => {}, { open: vi.fn() });
    const { run } = loadPlugin("onedrive", { OneDrive });

    run("cmdOneDrive");

    expect(OneDrive.open).toHaveBeenCalledTimes(1);
  });

  it("does not open a picker later when the SDK was still loading", async () => {
    const choose = vi.fn();
    const { confirm, getScript, requests, run, sandbox } = loadPlugin("dropbox");

    run("cmdDropbox");
    run("cmdDropbox");

    expect(getScript).toHaveBeenCalledTimes(1);
    expect(confirm).toHaveBeenCalledTimes(2);
    expect(confirm).toHaveBeenCalledWith(`${STILL_LOADING} Dropbox`, "notice", 3000);

    sandbox.Dropbox = { choose };
    requests[0].resolve();
    await flushMicrotasks();
    expect(choose).not.toHaveBeenCalled();

    run("cmdDropbox");
    expect(choose).toHaveBeenCalledTimes(1);
  });

  it("retries after a failed load", () => {
    const { apprise, confirm, getScript, requests, run } = loadPlugin("dropbox");

    run("cmdDropbox");
    run("cmdDropbox");
    requests[0].reject();

    expect(confirm).toHaveBeenCalledTimes(3);
    expect(confirm).toHaveBeenLastCalledWith(DROPBOX_FAILURE, "error", 3000);
    expect(apprise).not.toHaveBeenCalled();

    run("cmdDropbox");
    expect(getScript).toHaveBeenCalledTimes(2);
  });

  it("reports a synchronously rejected load once and retries on the next click", () => {
    const choose = vi.fn();
    const { apprise, confirm, getScript, requests, run, sandbox } = loadPlugin("dropbox");
    getScript.mockImplementationOnce(() => fakeRequest().reject());

    run("cmdDropbox");

    expect(apprise).toHaveBeenCalledTimes(1);
    expect(apprise).toHaveBeenCalledWith(DROPBOX_FAILURE);
    expect(confirm).not.toHaveBeenCalled();

    run("cmdDropbox");
    expect(getScript).toHaveBeenCalledTimes(2);
    expect(confirm).toHaveBeenCalledTimes(1);

    sandbox.Dropbox = { choose };
    requests[0].resolve();
    expect(choose).not.toHaveBeenCalled();
    expect(apprise).toHaveBeenCalledTimes(1);

    run("cmdDropbox");
    expect(choose).toHaveBeenCalledTimes(1);
  });

  it("reports failure when the script loaded but its global is missing, then retries", () => {
    const choose = vi.fn();
    const { apprise, confirm, getScript, requests, run, sandbox } = loadPlugin("dropbox");
    getScript.mockImplementationOnce(() => fakeRequest().resolve());

    run("cmdDropbox");

    expect(apprise).toHaveBeenCalledTimes(1);
    expect(apprise).toHaveBeenCalledWith(DROPBOX_FAILURE);
    expect(confirm).not.toHaveBeenCalled();

    run("cmdDropbox");
    expect(getScript).toHaveBeenCalledTimes(2);
    sandbox.Dropbox = { choose };
    requests[0].resolve();
    expect(choose).not.toHaveBeenCalled();

    run("cmdDropbox");
    expect(choose).toHaveBeenCalledTimes(1);
  });

  it("reports a pending load that finishes without its global once and retries", () => {
    const { apprise, confirm, getScript, requests, run } = loadPlugin("dropbox");

    run("cmdDropbox");
    run("cmdDropbox");
    requests[0].resolve();

    expect(confirm).toHaveBeenCalledTimes(3);
    expect(confirm).toHaveBeenLastCalledWith(DROPBOX_FAILURE, "error", 3000);
    expect(apprise).not.toHaveBeenCalled();

    run("cmdDropbox");
    expect(getScript).toHaveBeenCalledTimes(2);
  });

  it("retries only the Google script that failed", () => {
    const { getScript, requests, sandbox } = loadPlugin("dropbox");
    const loadGoogleDriveScripts = sandbox.loadGoogleDriveScripts as () => FakeRequest;

    const first = loadGoogleDriveScripts();
    requests[0].reject();
    expect(first.state()).toBe("rejected");

    const second = loadGoogleDriveScripts();
    expect(getScript.mock.calls).toEqual([
      ["https://accounts.google.com/gsi/client"],
      ["https://apis.google.com/js/api.js"],
      ["https://accounts.google.com/gsi/client"],
    ]);

    sandbox.google = { accounts: {} };
    sandbox.gapi = {};
    requests[1].resolve();
    requests[2].resolve();
    expect(second.state()).toBe("resolved");
  });

  it("reports failure when the loader returns no request", () => {
    const { apprise, confirm, sandbox } = loadPlugin("dropbox");
    const whenCloudSdkReady = sandbox.whenCloudSdkReady as (
      isReady: () => boolean,
      load: () => unknown,
      serviceName: string,
      failureText: string,
    ) => boolean;

    expect(
      whenCloudSdkReady(
        () => false,
        () => null,
        "Dropbox",
        DROPBOX_FAILURE,
      ),
    ).toBe(false);
    expect(apprise).toHaveBeenCalledTimes(1);
    expect(apprise).toHaveBeenCalledWith(DROPBOX_FAILURE);
    expect(confirm).not.toHaveBeenCalled();
  });

  it.each([
    {
      authenticate: "authenticateNextCloudOAuth",
      plugin: "nextcloud",
      ready: "nextcloud",
      missing: "oc",
    },
    {
      authenticate: "authenticateOwnCloudOAuth",
      plugin: "owncloud",
      ready: "oc",
      missing: "nextcloud",
    },
  ])("$plugin readiness uses its own global", ({ authenticate, plugin, ready, missing }) => {
    const client = { setInstance: vi.fn() };
    const { confirm, sandbox } = loadPlugin(plugin, { [ready]: client });
    expect(sandbox[missing]).toBeUndefined();

    (sandbox[authenticate] as (...args: Array<unknown>) => void)(
      vi.fn(),
      "Choose",
      true,
      "https://cloud.example.com",
      "Cloud",
    );

    expect(client.setInstance).toHaveBeenCalledWith("https://cloud.example.com");
    expect(confirm).not.toHaveBeenCalled();
  });
});
