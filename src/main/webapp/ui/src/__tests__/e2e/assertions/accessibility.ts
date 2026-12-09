import { createRequire } from "node:module";
import { expect, type Page } from "@playwright/test";
import type { AxeResults, RunOptions } from "axe-core";

const AXE_SCRIPT = createRequire(import.meta.url).resolve("axe-core/axe.min.js");

type Violation = { rule: string; targets: string[] };

/**
 * Runs the repository's axe-core inside the page on one region and fails on any
 * violation. The Vitest `expectAccessible` helper cannot run in Playwright.
 */
export async function expectNoAxeViolations(page: Page, selector: string, rules?: string[]): Promise<void> {
  if (!(await page.evaluate(() => "axe" in window))) {
    await page.addScriptTag({ path: AXE_SCRIPT });
  }
  const options: RunOptions = rules ? { runOnly: { type: "rule", values: rules } } : {};
  const violations = await page.evaluate(
    async ({ selector, options }) => {
      const { axe } = window as unknown as {
        axe: { run: (context: string, options: RunOptions) => Promise<AxeResults> };
      };
      const results = await axe.run(selector, options);
      return results.violations.map((violation) => ({
        rule: violation.id,
        targets: violation.nodes.map((node) => node.target.join(" ")),
      }));
    },
    { selector, options },
  );
  expect(violations satisfies Violation[], `axe violations in ${selector}`).toEqual([]);
}
