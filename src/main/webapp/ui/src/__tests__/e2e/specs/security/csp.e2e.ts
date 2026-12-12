import { expect, type Page, type Response } from "@playwright/test";
import { env } from "@/__tests__/e2e/env";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";

type CapturedCspViolation = {
  blockedURI: string;
  effectiveDirective: string;
  sourceFile: string;
};

declare global {
  interface Window {
    __rspaceCspViolations?: CapturedCspViolation[];
  }
}

function isDevServerViolation(violation: CapturedCspViolation): boolean {
  return violation.effectiveDirective === "connect-src" && /^wss?:\/\/localhost:5316\//.test(violation.blockedURI);
}

async function reportedViolations(page: Page): Promise<CapturedCspViolation[]> {
  const violations = await page.evaluate(() => window.__rspaceCspViolations ?? []);
  return violations.filter((violation) => !isDevServerViolation(violation));
}

test("workspace, document editor, and equation editor work under enforced CSP", async ({ page, pageWorkspace }) => {
  test.skip(!env.cspEnforced, "needs RSpace running with security.csp.mode=enforce and E2E_CSP_ENFORCED=true");
  const documentResponses: Response[] = [];
  page.on("response", (response) => {
    if (response.request().resourceType() === "document") {
      documentResponses.push(response);
    }
  });
  await page.addInitScript(() => {
    window.__rspaceCspViolations = [];
    document.addEventListener("securitypolicyviolation", (event) => {
      window.__rspaceCspViolations?.push({
        blockedURI: event.blockedURI,
        effectiveDirective: event.effectiveDirective,
        sourceFile: event.sourceFile,
      });
    });
  });

  await pageWorkspace.open();
  // Opening the editor replaces this document and its captured violations, so check them first.
  expect(await reportedViolations(page)).toEqual([]);
  const editor = await pageWorkspace.createBasicDocument();
  const field = await editor.getField("", 0);
  await field.insertEquation(String.raw`x^2 + \sqrt{y}`);

  const enforcedPolicies = documentResponses
    .map((response) => response.headers()["content-security-policy"])
    .filter((policy): policy is string => Boolean(policy));
  expect(enforcedPolicies.length).toBeGreaterThanOrEqual(2);
  expect(enforcedPolicies).toEqual(
    expect.arrayContaining([
      expect.stringContaining("script-src 'self' 'nonce-"),
      expect.stringContaining("style-src-elem 'self' 'nonce-"),
    ]),
  );
  const mathJaxDialogResponse = documentResponses.find((response) =>
    new URL(response.url()).pathname.endsWith("/scripts/externalTinymcePlugins/mathjax/dialog.html"),
  );
  const mathJaxPolicy = mathJaxDialogResponse?.headers()["content-security-policy"];
  expect(mathJaxPolicy).toContain(
    "style-src-elem 'self' 'unsafe-inline'; style-src-attr 'unsafe-inline'",
  );
  expect(mathJaxPolicy).not.toContain("style-src-elem 'self' 'nonce-");
  const applicationPolicies = documentResponses
    .filter((response) => response !== mathJaxDialogResponse)
    .map((response) => response.headers()["content-security-policy"])
    .filter((policy): policy is string => Boolean(policy));
  expect(applicationPolicies).not.toEqual(
    expect.arrayContaining([
      expect.stringContaining("style-src-elem 'self' 'unsafe-inline'; style-src-attr 'unsafe-inline'"),
    ]),
  );

  await expect
    .poll(() =>
      page.evaluate(() => ({
        hasMetaNonce: Boolean(document.querySelector<HTMLMetaElement>('meta[property="csp-nonce"]')?.nonce),
        noncedScriptCount: document.querySelectorAll("script[nonce]").length,
        unnoncedStyles: Array.from(document.querySelectorAll("style:not([nonce])")).map((style) => ({
          dataEmotion: style.getAttribute("data-emotion"),
          text: style.textContent?.slice(0, 120),
        })),
      })),
    )
    .toMatchObject({ hasMetaNonce: true, unnoncedStyles: [] });
  expect(await reportedViolations(page)).toEqual([]);
});
