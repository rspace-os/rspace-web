import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { expect, it } from "vitest";
import { generateResources } from "./resources.ts";
import { fixture } from "./test-helper.ts";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "../../../../../..");

function scratchDirectory(prefix: string): string {
  const scratch = resolve(root, "target/api-v2-scratch");
  mkdirSync(scratch, { recursive: true });
  return mkdtempSync(resolve(scratch, prefix));
}

/** Returns a function that type-checks the `.ts` files in `directory`, and what they import, and throws on errors. */
function compiler(directory: string): () => string {
  writeFileSync(
    resolve(directory, "tsconfig.json"),
    JSON.stringify({
      compilerOptions: {
        strict: true,
        noEmit: true,
        target: "ES2024",
        module: "ESNext",
        moduleResolution: "bundler",
        allowImportingTsExtensions: true,
        skipLibCheck: true,
      },
      include: ["*.ts"],
    }),
  );
  return () =>
    execFileSync(
      process.execPath,
      [resolve(root, "node_modules/typescript/bin/tsc"), "-p", resolve(directory, "tsconfig.json")],
      { encoding: "utf8", stdio: "pipe" },
    );
}

it("infers registry metadata as literals and rejects an operation that diverges from the shared shape", async () => {
  const directory = scratchDirectory("registry-types-");
  const shared = resolve(root, "src/main/webapp/ui/src/modules/common/api/v2");
  try {
    const document = fixture({
      components: {
        parameters: {
          ExamplesWhere: {
            in: "query",
            name: "where",
            "x-rspace-filter": { $ref: "#/components/x-rspace-filters/Instruments" },
          },
        },
        "x-rspace-filters": { Instruments: { selectors: {} } },
      },
      paths: {
        "/api/v2/examples": {
          get: {
            operationId: "example",
            tags: ["examples"],
            "x-rspace-operation": "LIST",
            parameters: [{ $ref: "#/components/parameters/ExamplesWhere" }],
          },
        },
        "/api/v2/examples/fields/{namespace}": {
          get: {
            operationId: "fields",
            tags: ["examples"],
            "x-rspace-operation": "RUNTIME_FIELDS",
            parameters: [{ in: "path", name: "namespace", schema: { type: "string", enum: ["a", "b"] } }],
          },
        },
      },
    });
    // Shaped like Orval's output for the fragment.
    const operations = (page: string) => `import type { ApiV2Where } from ${JSON.stringify(`${shared}/apiV2Where.ts`)};
type Params = { where?: ApiV2Where<"Instruments">; sort?: string; page?: ${page}; limit?: number; totals?: boolean; max?: number; depth?: number; fields?: { instruments?: string }; exclude?: { instruments?: string } };
type FieldParams = { q?: string; ids?: string; page?: number; limit?: number };
export const example = async (_params?: Params, _options?: RequestInit): Promise<{ id: number }> => ({ id: 1 });
export const getExampleQueryKey = (params?: Params) => ["/api/v2/examples", ...(params ? [params] : [])] as const;
export const fields = async (_namespace: "a" | "b", _params?: FieldParams, _options?: RequestInit): Promise<object> => ({});
export const getFieldsQueryKey = (namespace: "a" | "b", params?: FieldParams) => [\`/api/v2/examples/fields/\${namespace}\`, ...(params ? [params] : [])] as const;
`;
    mkdirSync(resolve(directory, "generated/examples"), { recursive: true });
    const target = resolve(directory, "generated/examples/examples.ts");
    writeFileSync(target, operations("number"));
    writeFileSync(
      resolve(directory, "generated/apiV2Resources.ts"),
      await generateResources(document, () => operations("number")),
    );
    writeFileSync(
      resolve(directory, "apiV2Resources.ts"),
      `export * from ${JSON.stringify(`${shared}/apiV2Resources.ts`)};\n`,
    );
    writeFileSync(
      resolve(directory, "check.ts"),
      `import type { apiV2Resources } from "./generated/apiV2Resources.ts";
type Equal<A, B> = (<T>() => T extends A ? 1 : 2) extends <T>() => T extends B ? 1 : 2 ? true : false;
type Assert<T extends true> = T;
export type Checks = [
  Assert<Equal<(typeof apiV2Resources)["examples"]["filterResource"], "Instruments">>,
  Assert<Equal<(typeof apiV2Resources)["examples"]["runtimeFieldNamespaces"], readonly ["a", "b"]>>,
];
`,
    );
    const compile = compiler(directory);
    expect(compile()).toBe("");
    writeFileSync(target, operations("string"));
    const errors = (() => {
      try {
        return compile();
      } catch (error) {
        return error instanceof Error && "stdout" in error ? String(error.stdout) : "";
      }
    })();
    expect(errors).toContain("generated/apiV2Resources.ts");
  } finally {
    rmSync(directory, { recursive: true, force: true });
  }
}, 20000);
