import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, describe, expect, it } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type LegacyGlobals = typeof globalThis & {
  witnessCheckboxHtml: (user: { username: string; fullName: string; email: string }) => string;
};

const legacy = globalThis as LegacyGlobals;
const webapp = resolve(__dirname, "../../..");

describe("witness picker", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/global.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/pages/signingProcess.js"), "utf8"));
  });

  it("shows names as text and keeps the raw username as the value", () => {
    document.body.innerHTML = legacy.witnessCheckboxHtml({
      username: "a'b",
      fullName: "<img src=x onerror=alert(1)>",
      email: "<b>e@x.org</b>",
    });

    expect(document.querySelector("img, b")).toBeNull();
    expect(document.body).toMatchTextContent("<img src=x onerror=alert(1)> (<b>e@x.org</b>)");
    expect(document.querySelector("input.witnesses")).toHaveAttribute("value", "a'b");
  });
});
