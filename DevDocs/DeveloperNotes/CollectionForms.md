# Collection forms

Create and edit pages render the fields of a [collection configuration](./TableListAdapters.md)
with `RenderFields`, so a table and its forms share one field definition.

## Render collection fields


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

A to-one relationship field keeps a `{ relationTo, value }` reference in the form, and a
`hasMany` field keeps an array of them, for static and remote options alike. The remote picker
converts the IDs in those references to and from its global-ID selection string.

Formisch stores a required reference object that starts empty as
`{ relationTo: undefined, value: undefined }` and reports it on those inner keys, so the field
shows the inner keys' type errors and a failed submit focuses the picker. For a translated
message, bind a required to-one field as `v.nonOptional(v.optional(reference), message)`: the
field then starts as `undefined`, and both an empty and a cleared picker report that message.

Custom controls must forward change events and the Formisch field
[focus and blur props](https://formisch.dev/react/api/useField/)
so touched state and the configured validation mode work.

The [form renderer](../../src/main/webapp/ui/src/modules/common/collection-form/RenderFields.tsx)
and [form types](../../src/main/webapp/ui/src/modules/common/collection-form/RenderFields.types.ts)
define the supported layout and control contracts.

## Unsaved changes

`DirtyNavigationProvider` asks once before a navigation that would discard any registered
editor's unsaved changes, and before the browser leaves the page. The app's root route and the
calendar router already render it; a test router that needs the prompt renders it in its root
route. Without a provider, registering does nothing.

Register a form that only needs the prompt with `<DirtyNavigationGuard dirty={dirty} />`. Use
`useDirtyNavigationGuard({ dirty, pending })` when the form also navigates by itself:

- call `release()` before leaving after a save or discard; it returns `true` when a navigation
  the user already confirmed will leave for this editor, so the form does not navigate again;
- wrap a navigation that carries this editor's draft to another route in `navigateWithDraft()`;
- pass `pending` while a submission runs, so Leave waits for it;
- pass `shouldBlockNavigation` when the editor survives some pathname changes, such as tabs.

A full-page navigation that must not ask, such as leaving an ended session, goes through
`leaveWithoutPrompt()` from `common/navigation/leaveWithoutPrompt.ts`.

## Why Formisch

Collection forms use Formisch (`@formisch/react`) rather than TanStack Form, which a few older
forms use. Formisch validates with Valibot, the same library as the generated API v2 schemas, so
a form validates with the generated write schema directly, and its per-field subscriptions let a
condition re-run only when its declared keys change. The existing TanStack Form forms are not
planned to move.
