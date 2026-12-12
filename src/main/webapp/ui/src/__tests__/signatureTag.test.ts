import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type LegacyGlobals = typeof globalThis & {
  RS: Record<string, unknown>;
  displayStatus: () => void;
  signatureSetFromJSON: (info: object) => void;
  signatureRecalculateStatus: () => void;
};

const legacy = globalThis as LegacyGlobals;
const webapp = resolve(__dirname, "../../..");

/** The tag's script up to its JSP-only ready handler: plain JavaScript. */
function extractSignatureTagFunctions(tag: string) {
  const scriptTag = /<script\b[^>]*>/i.exec(tag);
  const scriptEnd = tag.indexOf("$(document).ready(", scriptTag?.index ?? 0);
  if (!scriptTag || scriptTag.index === undefined || scriptEnd === -1) {
    throw new Error("signature tag script was not found");
  }
  return tag.slice(scriptTag.index + scriptTag[0].length, scriptEnd);
}

function loadSignatureTagFunctions() {
  const tag = readFileSync(resolve(webapp, "WEB-INF/tags/signature.tag"), "utf8");
  runLegacyScript(extractSignatureTagFunctions(tag));
}

describe("signature panel", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(webapp, "scripts/bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript(readFileSync(resolve(webapp, "scripts/global.js"), "utf8"));
    legacy.RS.msg = legacyMsg;
    legacy.displayStatus = () => {};
    loadSignatureTagFunctions();
  });

  beforeEach(() => {
    document.body.innerHTML = '<div class="signatureContainer"></div>';
  });

  it("recognises script tags case-insensitively", () => {
    expect(
      extractSignatureTagFunctions('<SCRIPT nonce="example">window.signatureLoaded = true;$(document).ready('),
    ).toBe("window.signatureLoaded = true;");
  });

  it("shows signer and witness names as text", () => {
    legacy.signatureSetFromJSON({
      id: 1,
      signerFullName: "<img src=x onerror=alert(1)>",
      signDate: "2026-12-02",
      witnesses: {
        "<s>witnessed</s>": "2026-12-02",
        "<i>pending</i>": null,
        "<u>declined</u>": "DECLINED",
      },
      hashes: [],
      status: "SIGNED_AND_LOCKED",
    });

    legacy.signatureRecalculateStatus();

    const panel = document.querySelector(".signatureContainer");
    expect(panel?.querySelector("img, s, i, u")).toBeNull();
    expect(panel).toMatchTextContent("<img src=x onerror=alert(1)>");
    expect(panel).toMatchTextContent("<s>witnessed</s>");
    expect(panel).toMatchTextContent("<i>pending</i>");
    expect(panel).toMatchTextContent("<u>declined</u>");
  });
});
