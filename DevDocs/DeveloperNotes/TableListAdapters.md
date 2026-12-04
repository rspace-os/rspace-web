# Connect an endpoint to Table List

Use the REST API v2 hook to show a REST API v2 collection in `TableList`. Tables can also show rows
already in the browser or rows from any other endpoint, without a backend collection; see
[Table List data sources](./TableListDataSources.md).

Read the [REST API v2 collection guide](./RestApiV2Collections.md) before adding a backend
collection. The experiment examples below are made up; RSpace has no experiments endpoint. See
[Table List interactions](./TableListInteractions.md) for reset controls, quick filters, and
selection.

## Design summary

Every remote table, REST API v2 or not, loads its rows through a
[`CollectionFetcher`](../../src/main/webapp/ui/src/modules/common/table-list/types.ts).
[`useTableList`](../../src/main/webapp/ui/src/modules/common/table-list/hooks/useTableList.ts) keeps the
table and query state and returns `tableProps` plus functions that change that state.

The OpenAPI reader validates the current generated contract with Valibot. Selector and runtime
flags must be booleans, and query/catalog limits must be positive integers; `maximumProjections`
may be zero. Runtime descriptors must include their catalog limits and `via` value.
Missing values are errors rather than client-side defaults. The list response must reference
a local Read component through `docs.items.$ref`.

Absent relationship/runtime extensions mean no such capabilities. Optional titles, picker metadata,
formats and row bounds remain optional. Nullable Java-record properties may be absent or explicitly
null, depending on the serializer; a null `defaultValue` means no default. Selector schemas support
the generator's scalar types, nullable type unions and nonempty scalar `oneOf` variants. Mixed
primitive variants use a text input. Other composition/reference forms are rejected in selectors.
Unrelated OpenAPI properties and extensions do not need table-specific validation.

## REST API v2 setup

Use this procedure for most new tables.

### 1. Use the generated read schema

Import the model and component schema generated from the backend contract. For an
instrument table, these are:

```ts
import type { InstrumentsRead } from "@/modules/common/api/v2/generated/models";
import { InstrumentsReadSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
```

Generated reads permit sparse responses. The adapter requires the selected fields at
runtime with `v.required(v.pick(...))`; do not duplicate the response schema. A domain
row type with different values or relationships supplies an explicit `mapDocument`.

The fictional configuration below assumes an `ExperimentsRead` model generated after
adding that backend resource. Real tables import their resource's generated model.

### 2. Define one collection configuration

A `CollectionConfig` describes the rows on the frontend. Each field entry holds both the field's API
type and how the table shows it.

```tsx
import type { CollectionConfig } from
  "@/modules/common/collection/config";

export const experimentConfig = {
  slug: "experiments",
  idField: "id",
  useAsTitle: "title",
  defaultColumns: ["title", "owner", "enabled", "modifiedAt"],
  listSearchableFields: ["title", "owner"],
  pagination: {
    defaultLimit: 25,
    limits: [10, 25, 50, 100],
  },
  labels: {
    singularKey: "experiments.labels.singular",
    pluralKey: "experiments.labels.plural",
    descriptionKey: "experiments.labels.description",
  },
  fields: [
    {
      name: "id",
      type: "text",
      labelKey: "experiments.fields.id",
      readOnly: true,
      list: false,
    },
    {
      name: "title",
      type: "text",
      labelKey: "experiments.fields.title",
      maximumLength: 255,
    },
    {
      name: "owner",
      type: "text",
      labelKey: "experiments.fields.owner",
    },
    {
      name: "ownerId",
      type: "number",
      labelKey: "experiments.fields.ownerId",
      readOnly: true,
      list: false,
    },
    {
      name: "enabled",
      type: "boolean",
      labelKey: "experiments.fields.enabled",
    },
    {
      name: "modifiedAt",
      type: "dateTime",
      labelKey: "experiments.fields.modifiedAt",
      readOnly: true,
    },
  ],
} satisfies CollectionConfig<ExperimentsRead>;
```

The adapter replaces field capabilities with the generated API rules. The table cannot offer an unsupported sort or filter.

### Declared object arrays

Use `type: "array"` with a non-empty `fields` list of named child fields. Child fields reuse
scalar metadata such as `required`, `nullable`, `readOnly`, `defaultValue` and
`writeConstraints`. Embedded `type: "object"` and array children declare their own fields,
so custom editors receive the complete recursive definition. Configuration resolution
rejects duplicate names, cycles, missing children and embedded relationships.

Arrays and embedded objects cannot be filtered or sorted. Set `form: false` for a dedicated
editor outside `RenderFields`, or provide `form.component` for a custom editor that receives
`form`, `disabled`, `fieldConfig` and the control's `id`, `describedBy` and `invalid` state.
The shared field wrapper handles labels, errors and visibility conditions; read-only fields
disable their custom editor. Embedded children use their parent editor and cannot
declare query capabilities. There is no generic row editor. Relationship fields
retain their existing `hasMany` behavior; scalar multiplicity remains deferred.

The table-metadata generator (`scripts/api-v2-valibot/tableMetadata.ts`) follows the list
response's `docs.items` reference to its Read component. Each declared array or object property publishes recursive backend `FieldSchema[]`
directly in `x-rspace-fields`. The adapter uses these children for the configured field,
including child types, titles, required/nullable/read-only flags, defaults and write constraints.
The extension remains on the property when `items` uses a named reference, as `roleSources`
does. The generator does not derive children from that reference or from a resource's name.
Configured array/object fields must have this extension when using generated metadata;
handwritten metadata can retain the configured child definitions. Invalid or empty recursive
definitions fail `generate:api-v2`. Array row bounds come from `minItems` and `maxItems`.

### Fields of a relationship target

A collection config declares a relationship once. If an experiment schema uses an `owner`
relationship instead of the scalar owner in the example above, the adapter derives one optional
field for each `<relationship>.<field>` selector in `x-rspace-filter`, such as `owner.name`,
labelled "Owner → Name". You need not declare each target field separately. The adapter also
exposes published relationship fields when their owner is absent from the collection config, such
as `createdBy.username` and `updatedBy.username`. These fields remain filter-only and serialize the
published selector without adding response fields.

`createApiV2CollectionAdapter` makes each derived field an optional hidden column and sets
`form: false`. A published field with operators is also a filter field. A field without operators
is only a column. For example, a global ID derived from an ID has no operators and does not appear
in the filter panel. The adapter excludes the relationship wire fields `value` and `relationTo`.

Derived field values come from the expanded relationship. When a derived field is visible, the
adapter requests `depth=1`. The document schema validates every value a row carries, and Valibot
drops undeclared keys, so the owner relationship's expanded `value` schema must declare each target
field the table lists; the adapter throws when it does not. The generated read schemas declare the
whole expanded read document. The renderer reads each value through its owner relationship. Sparse
field requests select the owner relationship instead of the dotted selector.

The field label combines the translated relationship label and the target field label, such as
"Owner → Name". Built-in target fields use the shared `common:tableList.targetFields.<field>`
catalog label ahead of the server title, so "Bookable item → Instrument name" becomes
"Bookable item → Name". Unknown target fields use the server title, then the field name.
Explicit labels for configured structured child fields are retained. An owner without a configured
field uses `common:tableList.fields.<owner>`, such as "Created by", then the published
`viaTitle`, then the owner name. A metadata-derived identity field takes its
label from the same `common:tableList.fields.<selector>` key.

The adapter retains label keys, literal titles and relationship metadata. React resolves them through
`useFieldLabels`, including the shared `common:` keys, so labels follow the active language without
rebuilding the adapter or fetching records again. An explicit `label`, including an empty string,
overrides the complete derived label. Unqualified field keys resolve in `common`; keys from another
namespace include that namespace explicitly.

### Search fields

Use `listSearchableFields` as an explicit search allowlist. A selector can name a direct field or
one field of a relationship target.

```ts
listSearchableFields: ["title", "owner.name"]
```

The REST API v2 adapter requires each selector in `x-rspace-filter.selectors`. Each selector must
support `=contains=` and describe text. Only one relationship hop is supported.

The Search records input combines selectors with OR, then combines that group and an
advanced filter with AND. Remote tables commit search input after 300 ms. Enter and Clear commit
immediately. Client-side tables search immediately.

Do not add every published selector to the allowlist. Each added selector creates another pattern
comparison. The adapter rejects an allowlist above the API comparison limits.

You can split large configuration parts into files. Keep the final exported value as one `CollectionConfig`.

```ts
export const experimentFields = [
  // Field entries.
] satisfies CollectionConfig<ExperimentsRead>["fields"];

export const experimentConfig = {
  // Collection settings.
  fields: experimentFields,
} satisfies CollectionConfig<ExperimentsRead>;
```

### 3. Add custom renderers when required

Keep a custom renderer on the field that owns it. List each extra sparse field in `dependencies`.

```tsx
{
  name: "owner",
  type: "text",
  labelKey: "experiments.fields.owner",
  list: {
    dependencies: ["ownerId"],
    renderCell: ({ row }) => (
      <OwnerLink id={row.ownerId}>{row.owner}</OwnerLink>
    ),
  },
}
```

The REST API v2 adapter includes `ownerId` in the sparse field request. The column can remain
hidden.

Move renderers to a separate UI file when the configuration becomes difficult to scan.

### 4. Use the REST API v2 hook

Pass a registry entry to `useApiV2TableList`. The shared transport owns authentication,
response validation and HTTP problem errors. Register new resources using their generated
operations and query-key getters in `apiV2Resources.ts`; unsupported operations stay absent.

```tsx
const table = useApiV2TableList({
  resource: apiV2Resources.instruments,
  config: instrumentConfig,
  documentSchema: InstrumentsReadSchema,
  query: { keepPreviousData: true },
});
```

Use the generated component schema for `documentSchema`. The adapter validates the
selected projection with `v.required(v.pick(schema, selected))`. Empty fieldsets are
omitted. `validateRows` remains a plain function for checks such as interval ordering.
Tests and stories supply fake entries with the same `{ request, queryKey }` read slots.
There is no endpoint, fetch, header or token injection.

Queries use generated keys and cache wire responses; observer `select` functions map
those responses to table pages. `request.authScope` participates in selection resets
and `dataScope`, never cache keys. Identity changes reload through the token provider.

The hook reads the resource fields, filters, sort rules, and limits from
`modules/common/api/v2/generated/tableListMetadata.ts`, which `pnpm run generate:api-v2` writes from the
OpenAPI document (`scripts/api-v2-valibot/tableMetadata.ts`). It creates REST API v2 query parameters,
sends the collection request through its generated registry operation, and returns mapped rows and a row count.

The metadata ships with the frontend build, so it changes only when `generate:api-v2` runs again and the frontend is rebuilt.

A configured `select` field over an enum selector may offer only values the API publishes for that selector. Building
the adapter fails otherwise, unless the field is one of the definition's `localFields`.

By default, a REST API v2 table requests its visible fields. Use a fixed projection for a small
collection with lightweight fields. This can avoid refetching after each column selection.

```tsx
request: {
  projection: { fixed: ["id", "title", "owner", "modifiedAt"] },
},
```

The field names are checked against the document type. The adapter still adds the configured ID,
title, and renderer dependency fields. With a fixed projection, changing column visibility or order is
a local presentation change. Filtering, sorting, and pagination still create new server requests.

### 5. Change common query behavior

Pass `query: { staleTime: 30_000, gcTime: 5 * 60_000, retry: 2, refetchInterval: false,
keepPreviousData: true }` in the hook options.

The hook keys queries by the effective API request parameters. Filter, sort, or page changes create
the corresponding cache entry. Presentation changes reuse the current query when they do not change the
effective field projection.

The hook passes an `AbortSignal` to the generated request. TanStack Query can cancel an obsolete request.

## Reuse collection fields in forms

Use `RenderFields` when a create or edit page uses the same collection field configuration. Pass
the resolved fields and a Formisch form store.

```tsx
const fields = resolveCollectionConfig(experimentConfig).fields;
const form = useForm({ schema: ExperimentInputSchema, initialInput });

<Form of={form} onSubmit={saveExperiment}>
  <RenderFields fields={fields} form={form} />
</Form>
```

Set `form: false` for a field that the form must omit. A field form configuration can set its
description, widget, width, or display condition. `RenderFields` also supports row and section
layout entries.

Build a field, section or row condition with `dependsOn(keys, when)`, and select option
disabling with `optionsDependOn(keys, test)`, from `collection-form/dependencies.ts`. Each
declared key gets its own Formisch subscription, so the condition re-runs only when one of its
keys changes, and `when` can read only those keys from `data`; any other read is not
subscribed. A form with conditions creates its store with `useCollectionForm`, which returns the
store with the schema it was built from, and passes both to `RenderFields`:

```tsx
const { form, schema } = useCollectionForm({ schema: ExperimentInputSchema, initialInput });

<RenderFields fields={fields} form={form} schema={schema} />
```

`RenderFields` checks every declared key against that schema's `entries` and throws for a key
the schema lacks, or when keys are declared without a schema. Sections and rows inherit the
schema. The schema must be a Valibot object, loose object or strict object; variant and
intersect roots are not supported.

Scalar, select and relationship fields render in a Base UI `Field`, which names, describes and
marks invalid the Base UI control inside it. A control Base UI does not wire, such as the
native textarea, keeps its own `id`, `aria-describedby` and `aria-invalid`. Array and object
editors keep the plain field frame and receive those attributes as props.

In WebKit only, the shared `Input` hides native time text for empty, controlled time fields
while unfocused, so Safari's stand-in current time cannot look like a selected time. Other
engines keep their `--:--` hint. Focus restores the native editor, and a half-typed time
(`validity.badInput`) stays visible after blur. See the `DesignSystem/Input` time stories.

A relationship field uses `relationshipSources` when its target has a registered remote source.
Otherwise, pass static choices through `relationshipOptions`. Pass
`relationshipOptionAvailability` when another record can make an option unavailable.

With `hasMany`, both static and remote relationship fields keep an array of IDs in the form.
The remote picker converts that array to and from its global-ID selection string.

Custom controls must forward change events and the Formisch field
[focus and blur props](https://formisch.dev/react/api/useField/)
so touched state and the configured validation mode work.

The [form renderer](../../src/main/webapp/ui/src/modules/common/collection-form/RenderFields.tsx)
and [form types](../../src/main/webapp/ui/src/modules/common/collection-form/RenderFields.types.ts)
define the supported layout and control contracts.

## Related guides

See [Table List interactions](./TableListInteractions.md) for shared interactions and filters,
and [Table List data sources](./TableListDataSources.md) for rows already in the browser and other
endpoints.

API v2 tables load count-free pages and request `totals=true` separately once per
filter/sort combination. The total uses the same `api-v2` resource, endpoint and
authorization prefix as page queries, without paging or column projection in its
key. Invalidate that prefix after writes to refresh both the current page and its
total. Until the total arrives, pagination shows “of many”; next-page availability
always follows the page response's `hasNextPage`.

When wire and domain objects differ, pass `mapDocument` with the generated schema.
The adapter validates `v.required(v.pick(schema, selected))` before invoking the mapper.
The mapper receives that validated projection and preserves the domain's unavailable/error
behavior. Without a mapper, the option type requires the schema output to fit the document
type. Only the adapter contains a documented projection assertion, because columns are
chosen at runtime; callers do not cast. The adapter accepts both `docs` collection envelopes
and catalogue `items` pages and maps their count and next-page information.

When caching wire responses, previous pages are reused only while the column selection matches. Newly selected fields wait for the next response instead of validating an older projection.

Collection list envelopes expose `docs`, `page`, `limit` and `hasNextPage`, plus optional
`totalDocs` and `totalIsLowerBound`. Request `page + 1` when `hasNextPage` is true; derive
a previous page from `page > 1` and page counts from `ceil(totalDocs / limit)` only for exact totals.
The separate `/count` endpoint and bounded `max` semantics remain unchanged.
