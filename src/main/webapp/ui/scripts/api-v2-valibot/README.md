# API v2 Valibot adapter

`pnpm generate:api-v2` runs `run.ts` with Node, which runs TypeScript directly. It calls Orval's `generate` with
`orval.config.ts` for the HTTP client and Orval's reusable Valibot output, then the steps in `generate.ts`,
`resources.ts`, `filters.ts` and `tableMetadata.ts`, in that order, and stops at the first failing step, naming it.
Both Orval projects read the committed API v2 OpenAPI document. The adapter reads `generated/valibot/native.ts` unchanged
and writes `schemas.ts` and `operations.ts` beside it. Biome then checks and formats all three
files, as Orval does for its own output. No schema translator is retained.

The registry emitter (`resources.ts`) reads tags and explicit `x-rspace-operation` metadata from OpenAPI and writes
`generated/apiV2Resources.ts` with request functions and query-key references. CUSTOM-only tags are omitted; runtime fields
use the RUNTIME_FIELDS kind. This step runs explicitly after the Valibot adapter. It also writes
`generated/guaranteedReadFields.ts` from the `x-rspace-read-guaranteed` extension on each READ operation's `*Read`
schema, for `apiV2Selected.ts`, and `generated/apiV2ReadSchemas.ts`, which maps each of those resources to its
`*Read` Valibot schema. The map is a separate module so importing the registry does not load every schema.
Each registry entry also carries `filterResource` (the list's `x-rspace-filter`, omitted when the list has none) and
`runtimeFieldNamespaces` (the runtime-field path parameter's enum). The registry ends with per-resource assertions
that each list and runtime-field operation is assignable to `ApiV2ListOperation` and `ApiV2RuntimeFieldsOperation`,
so a resource that diverges from the shared shape fails `pnpm tsc`.

`mutators.ts` chooses each operation's transport mutator for `orval.config.ts`: binary-only successes use
`apiV2BlobFetch`, an explicit allowlist uses `apiV2HeadersFetch`, and unsupported success shapes or unread `ETag`
headers fail generation.

The filter step (`filters.ts`) reads `components.x-rspace-filters` and classifies every selector once
(`filterCatalog`): its value kind (enum values included), operators and wildcard support. It fails on value schemas it
cannot type. It writes `generated/filters.ts` from that catalog: per filter, each filterable selector with its allowed
RSQL operators and value type. It then narrows each Orval `<Name>Parameter = string`
model for a `where` parameter that carries `x-rspace-filter` to `ApiV2Where<"<Filter>">`, and fails if Orval's model shape
changes. This is the adapter's only rewrite of Orval output. `orval.config.ts` gives the same
operations `apiV2SerializeQuery` as Orval's `paramsSerializer`, so a `where` object reaches the server as RSQL.

The table metadata step (`tableMetadata.ts`) reads each LIST operation's sort, filter, limit, field and runtime-field
extensions. It takes each filter's selectors from `filterCatalog` in `filters.ts`, so the typed `where` objects and the
table list classify a selector the same way; enum selectors keep their published `values`. It validates the rest with
the Valibot schemas in `src/modules/common/table-list/api-v2/metadataSchemas.ts`, and writes
`generated/tableListMetadata.ts` for the table list, so the browser never fetches or parses the OpenAPI document for
it. It fails generation on metadata the table list cannot use, such as an unknown operator, a non-positive limit, a
default sort on an unsortable field, or a runtime-field catalog that is not a RUNTIME_FIELDS route. Like every step,
it imports only relative `.ts` modules, bare packages and types, because plain `node` does not resolve `@/`. The
modules it shares with the app (`metadataSchemas.ts`, `schemaPrimitives.ts`, `utils/sortRuleFromToken.ts` and
`collection/relationshipFilterPicker.ts`) follow the same rule.

The schema-only preflight rejects unsupported keywords, formats, references and
inline schemas, including errors and headers. New schema constructs require an
explicit extension of the supported subset and tests; Orval accepting a construct
does not bypass this drift check. `DevDocs/DeveloperNotes/RestApiV2FrontendClient.md` explains why Orval's own strict
mode stays off.

Orval 8.52 emits `v.readonly()` for `readOnly` arrays and types each lazy reference that closes a
cycle with the exported input and output types it generates. Native validation actions are kept as
Orval emits them, including `v.url()` for `format: uri` and Unicode-aware lengths.

`schemas.ts` preserves the `<ComponentName>Schema` exports. Orval's `modelTypeChecks` option, which `orval.config.ts`
points at the HTTP models, appends two-way assignability assertions between each component schema and its model to
`native.ts`, compiled by `pnpm tsc`. `generate.ts` fails generation on a skipped or missing component (see the DevDocs page).

`operations.ts` registers JSON bodies and JSON success schemas by operation ID,
status and media type. It keeps public and browser-session metadata, and empty
entries for downloads and empty responses. Binary bodies are omitted. Duplicate
operation IDs, missing JSON schemas and missing native exports fail generation.
Because native output selects one body and one response schema, distinct JSON
request media schemas or distinct JSON success schemas fail with a request for
synthetic operations. They must never silently map to a single native schema.

Objects retain Orval's native parsing behavior. `orval.config.ts` maps `format: date-time` to `Temporal.Instant`
through `formatType`, so each date-time schema ends in a `Temporal.Instant.from` transform. The transport validates
the original JSON and returns it with only those date-times replaced by the decoded instants (`withDecoded.ts`),
preserving extension members and runtime metadata even when a schema's parsed output strips them. Projection code
keeps its existing schema exports and can still pick and require object members.

Decode once: transport output is never parsed again with a schema that decodes, because the schema's leading
`v.string()` rejects the instant it produced. The table-list adapter turns instants back into text first
(`encodeInstants`), and other code that re-parses transport output wraps its schema in `withoutDecoding`, which fails
`tsc` once that schema gains a date-time. An `allOf` whose members share a date-time field would fail Valibot's
intersect merge, because two decoded instants are distinct objects; no such schema exists today. Query keys hash
instants by value through `toJSON`, but React Query's partial key matching walks own keys, which an instant lacks, so
it treats any two instants as equal: invalidate by operation (path) keys, not by keys that contain instant parameters.

Fragment tests generate native schemas through the pinned Orval installation and
exercise their behavior through the adapter. Type tests check the registry's inferred metadata.

The scripts name generated exports with Orval's own helpers (`pascal`, `camel`, `sanitize`, `getTagKey`
and `Verbs`, imported from `orval`), so registry and adapter names always match Orval's output.
Importing Orval loads esbuild, which only works in Node's realm, so these tests and the
`api-v2-invalidation` checks form the `scripts` Vitest project in the node environment, separate from the
`jsdom` and `node` projects. `pnpm test` runs all three; `pnpm test --project scripts` runs only these. CI runs them
in the Vitest job and again after regeneration in the `api-v2-contract` job.
