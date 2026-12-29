import { spawnSync } from "node:child_process";
import { cpSync, existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { expect, it } from "vitest";
import { API_V2_DIR, parseOpenApiDocument } from "../api-v2-valibot/openapi.ts";
import { invalidatedKeyCalls, invalidatedPrefixes, mutationOptionsSource } from "./generatedInvalidations";
import { getOperations } from "./index";

const ui = resolve(import.meta.dirname, "../..");
const scratchRoot = resolve(ui, "../../../../target/api-v2-scratch");
function scratch() {
  mkdirSync(scratchRoot, { recursive: true });
  return mkdtempSync(resolve(scratchRoot, "api-v2-generation-"));
}
function generatedFiles(directory: string): string[] {
  return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const path = resolve(directory, entry.name);
    if (entry.isDirectory()) return entry.name === "valibot" ? [] : generatedFiles(path);
    return path.endsWith(".ts") ? [path] : [];
  });
}

it("retains operation IDs over a complete scratch generation through run.ts", () => {
  const directory = scratch();
  try {
    // run.ts and the modules it loads at runtime; type-only imports are erased.
    for (const file of [
      "orval.config.ts",
      "biome.jsonc",
      "scripts/api-v2-invalidation",
      "scripts/api-v2-valibot",
      "src/modules/common/api/v2/crossResourceInvalidation.ts",
      "src/modules/booking/api/invalidationRules.ts",
      "src/modules/common/language/invalidationRules.ts",
      "src/modules/common/api/v2/apiV2SerializeQuery.ts",
      "src/modules/common/api/v2/apiV2Where.ts",
      "src/modules/common/api/v2/openApiReferences.ts",
      "src/modules/common/collection/relationshipFilterPicker.ts",
      "src/modules/common/table-list/api-v2/metadataSchemas.ts",
      "src/modules/common/table-list/api-v2/schemaPrimitives.ts",
      "src/modules/common/table-list/utils/sortRuleFromToken.ts",
    ]) {
      const target = resolve(directory, file);
      mkdirSync(resolve(target, ".."), { recursive: true });
      cpSync(resolve(ui, file), target, { recursive: true });
    }
    // Targets without params on queries with an inline and a `$ref` path parameter (orval-labs/orval#4666), which the
    // committed rules may not have.
    writeFileSync(
      resolve(directory, "src/modules/common/api/v2/crossResourceInvalidation.ts"),
      `export const crossResourceInvalidation: ReadonlyArray<{
        onMutations: readonly string[];
        invalidates: ReadonlyArray<{ query: string; params?: readonly string[] }>;
      }> = [
        {
          onMutations: ["createMaintenance"],
          invalidates: [{ query: "getInstrumentRuntimeFields" }, { query: "getInstrument" }],
        },
      ];`,
    );
    // Biome's VCS integration needs a non-empty ignore file beside its configuration.
    writeFileSync(resolve(directory, ".gitignore"), "# scratch API v2 generation\n");
    const spec = process.env.API_V2_GENERATION_SPEC ?? resolve(API_V2_DIR, "openapi.generated.json");
    const api = resolve(directory, "src/modules/common/api/v2");
    cpSync(spec, resolve(api, "openapi.generated.json"));
    writeFileSync(
      resolve(api, "apiV2Fetch.ts"),
      `
      export type ErrorType<E> = Error;
      export type BodyType<B> = B;
      export function apiV2Fetch<T>(_url: string, _init?: RequestInit & { operationId?: string }): Promise<T> { throw new Error("stub"); }
      export function apiV2HeadersFetch<T>(_url: string, _init?: RequestInit & { operationId?: string }): Promise<{ body: T; headers: Headers }> { throw new Error("stub"); }
      export function apiV2BlobFetch<T = Blob>(_url: string, _init?: RequestInit & { operationId?: string }): Promise<{ body: Blob; headers: Headers }> { throw new Error("stub"); }
    `,
    );
    const result = spawnSync(process.execPath, ["scripts/api-v2-valibot/run.ts"], {
      cwd: directory,
      env: { ...process.env, PATH: `${resolve(ui, "../../../../node_modules/.bin")}:${process.env.PATH}` },
      encoding: "utf8",
      timeout: 60_000,
    });
    expect(result.status, `${result.stdout}\n${result.stderr}`).toBe(0);
    for (const output of ["valibot/native.ts", "valibot/schemas.ts", "apiV2Resources.ts", "tableListMetadata.ts"]) {
      expect(existsSync(resolve(api, "generated", output)), output).toBe(true);
    }
    const files = generatedFiles(resolve(api, "generated"));
    expect(files.length).toBeGreaterThan(0);
    const options = mutationOptionsSource(
      files.map((file) => readFileSync(file, "utf8")).join("\n"),
      "createMaintenance",
    );
    expect(invalidatedPrefixes(options ?? "").sort()).toEqual(["/api/v2/instruments/", "/api/v2/instruments/fields/"]);
    expect(invalidatedKeyCalls(options ?? "").filter((call) => call.startsWith("getGetInstrument"))).toEqual([]);
    let operationCount = 0;
    for (const file of files) {
      const source = readFileSync(file, "utf8");

      operationCount += [...source.matchAll(/operationId:\s*["']/g)].length;
    }
    const operations = getOperations(parseOpenApiDocument(readFileSync(spec, "utf8")));
    expect(operationCount).toBe(operations.length);
    for (const operation of operations.filter(({ operationId }) =>
      /^(get|create|createOrReplace|rotate)(User)?BookingCalendarSubscription$/.test(operationId),
    )) {
      const declaration = `export const ${operation.operationId} =`;
      const source = files.map((file) => readFileSync(file, "utf8")).find((source) => source.includes(declaration));
      expect(source, operation.operationId).toBeDefined();
      const body = source?.split(declaration)[1].split("export const")[0];
      expect(body, operation.operationId).toContain("return apiV2HeadersFetch");
    }
  } finally {
    rmSync(directory, { recursive: true, force: true });
  }
}, 90_000);
