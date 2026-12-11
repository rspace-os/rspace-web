import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type AuthWindow = { closed: boolean; readonly document: Document; close: () => void };
type LegacyGlobals = typeof globalThis & {
  $: { Deferred: () => { resolve: (w: AuthWindow) => { promise: () => unknown } } };
  RS: {
    openInNewWindow: (url: string) => unknown;
    openOauthAuthorizationWindow: (
      url: string,
      redirectUri: string,
      successSelector: string,
      onSuccess: (w: AuthWindow) => void,
    ) => void;
  };
};

const legacy = globalThis as LegacyGlobals;
const webapp = resolve(__dirname, "../../..");

/** A popup still on the provider's origin: reading its document throws, as cross-origin access does. */
function providerWindow(): AuthWindow {
  return {
    closed: false,
    get document(): Document {
      throw new DOMException("Blocked a frame from accessing a cross-origin frame.", "SecurityError");
    },
    close: vi.fn(),
  };
}

function startPolling(authWindow: AuthWindow) {
  legacy.RS.openInNewWindow = () => legacy.$.Deferred().resolve(authWindow).promise();
  const setInterval = vi.spyOn(window, "setInterval").mockReturnValue(42 as unknown as ReturnType<typeof setInterval>);
  const clearInterval = vi.spyOn(window, "clearInterval").mockImplementation(() => {});
  const onSuccess = vi.fn();
  legacy.RS.openOauthAuthorizationWindow("/box/authorize", "/box/redirect_uri", "#ok", onSuccess);
  const tick = setInterval.mock.calls[0][0] as () => void;
  return { tick, clearInterval, onSuccess };
}

describe("RS.openOauthAuthorizationWindow", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/global.js"), "utf8"));
  });

  afterEach(() => vi.restoreAllMocks());

  it("stops polling once the user closes the popup", () => {
    const authWindow = providerWindow();
    const { tick, clearInterval, onSuccess } = startPolling(authWindow);

    tick();
    expect(clearInterval).not.toHaveBeenCalled();

    authWindow.closed = true;
    tick();
    expect(clearInterval).toHaveBeenCalledWith(42);
    expect(onSuccess).not.toHaveBeenCalled();
  });

  it("stops polling after ten minutes of one poll a second", () => {
    const { tick, clearInterval } = startPolling(providerWindow());

    for (let i = 0; i < 600; i++) tick();
    expect(clearInterval).not.toHaveBeenCalled();

    tick();
    expect(clearInterval).toHaveBeenCalledWith(42);
  });
});
