import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, describe, expect, it, vi } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type LegacyGlobals = typeof globalThis & {
  RS: {
    msg: (key: string, ...args: unknown[]) => string;
    ajaxFailed: (action: string, pageWasBlocked: boolean, jqxhr: { status: number; responseText: string }) => void;
  };
  apprise: (message: string) => void;
};

const legacy = globalThis as LegacyGlobals;
const webapp = resolve(__dirname, "../../..");

describe("RS.ajaxFailed", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/global.js"), "utf8"));
    legacy.RS.msg = (key, ...args) => `${key}(${args.join("|")})`;
  });

  function failureMessage(status: number) {
    const apprise = vi.fn();
    legacy.apprise = apprise;
    legacy.RS.ajaxFailed("Copy", false, { status, responseText: "Each copy needs a name." });
    return apprise.mock.lastCall?.[0] as string;
  }

  it("describes a rejected request as invalid, not as unauthorised", () => {
    expect(failureMessage(400)).toBe(
      "legacyjs.ajax.failed(Copy|legacyjs.ajax.status.badRequest(400)|Each copy needs a name.)",
    );
  });

  it("still describes a refused request as unauthorised", () => {
    expect(failureMessage(403)).toContain("legacyjs.ajax.status.unauthorised(403)");
  });
});
