import { resolve } from "node:path";
import { generate as orval } from "orval";
import { generateFilterFiles } from "./filters.ts";
import { generateFiles } from "./generate.ts";
import { API_V2_DIR, readApiV2OpenApi } from "./openapi.ts";
import { generateResourceFile } from "./resources.ts";
import { generateTableMetadataFile } from "./tableMetadata.ts";

const ui = resolve(import.meta.dirname, "../..");
const generated = resolve(API_V2_DIR, "generated");
const document = readApiV2OpenApi();

// Order matters: the HTTP project's `clean: true` would delete adapter output written before it.
const steps: [string, () => Promise<void>][] = [
  ["Orval", () => orval(resolve(ui, "orval.config.ts"), ui, { throwOnError: true })],
  ["Valibot adapter (generate.ts)", () => generateFiles(document, resolve(generated, "valibot"))],
  ["resource registry (resources.ts)", () => generateResourceFile(document, generated)],
  ["filter types (filters.ts)", () => generateFilterFiles(document, generated)],
  [
    "table metadata (tableMetadata.ts)",
    () => generateTableMetadataFile(document, resolve(generated, "tableListMetadata.ts")),
  ],
];

for (const [name, step] of steps) {
  try {
    await step();
  } catch (error) {
    console.error(`generate:api-v2 failed at ${name}:`, error);
    process.exit(1);
  }
}
