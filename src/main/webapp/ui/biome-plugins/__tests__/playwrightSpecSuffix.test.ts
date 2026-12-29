import { spawnSync } from "node:child_process";
import { cpSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { describe, expect, it } from "vitest";

const UI_ROOT = resolve(import.meta.dirname, "../..");
// Biome is a dev dependency of the repository root package.
const BIOME = join(UI_ROOT, "../../../../node_modules/.bin/biome");

const PLAYWRIGHT_SPEC = `import { test } from "@/__tests__/e2e/fixtures/flows";

test("signs in", async () => {});
test.describe.serial("in order", () => {});
`;

// Lints `source` saved at `path` next to a copy of the real config, so biome.jsonc's
// plugin includes apply (Biome skips plugins for --stdin-file-path input).
function reportsMisnamedSpec(path: string, source = PLAYWRIGHT_SPEC): boolean {
  const root = mkdtempSync(join(tmpdir(), "biome-plugin-"));
  try {
    cpSync(join(UI_ROOT, "biome.jsonc"), join(root, "biome.jsonc"));
    cpSync(join(UI_ROOT, "biome-plugins"), join(root, "biome-plugins"), { recursive: true });
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
    const result = spawnSync(BIOME, ["lint", "--vcs-enabled=false", path], { cwd: root, encoding: "utf8" });
    const output = `${result.stdout}${result.stderr}`;
    // Guards the negative cases: a config error or skipped file would also report nothing.
    if (!output.includes("Checked 1 file")) throw new Error(`Biome did not lint ${path}:\n${output}`);
    return output.includes("Playwright only runs");
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

describe("playwright-spec-suffix Biome plugin", () => {
  it.each([
    "src/__tests__/e2e/specs/auth/loginSettledResult.spec.ts",
    "src/__tests__/e2e/specs/auth/loginSettledResult.ts",
    "src/modules/zenodo/__tests__/zenodo.e2e.tsx",
  ])("reports Playwright tests in %s, which no runner picks up", (path) => {
    expect(reportsMisnamedSpec(path)).toBe(true);
  });

  it.each([
    "src/__tests__/e2e/specs/auth/loginSettledResult.e2e.ts",
    "src/__tests__/e2e/specs/api/documents.api.spec.ts",
  ])("allows Playwright tests in %s", (path) => {
    expect(reportsMisnamedSpec(path)).toBe(false);
  });

  it("allows test.step helpers and local functions named test", () => {
    const helper = `import { test } from "@/__tests__/e2e/fixtures/flows";
export const step = () => test.step("Given a document", async () => {});
const check = async (id: string) => id;
export const run = (config: { id: string }) => check(config.id).then(() => test(config.id));
`;
    expect(reportsMisnamedSpec("src/__tests__/e2e/components/shared/helper.ts", helper)).toBe(false);
  });
});
