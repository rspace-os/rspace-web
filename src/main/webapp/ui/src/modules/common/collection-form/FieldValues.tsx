import { type FormStore, useField } from "@formisch/react";
import { type ReactNode, useContext } from "react";
import { CollectionFormSchemaContext } from "./collectionFormSchema";

type Values = Readonly<Record<string, unknown>>;
type Render = (data: Values) => ReactNode;

/**
 * Hands `children` the current values of `keys`, re-rendering only when one of them changes. Each
 * key gets its own subscriber with one `useField`, keyed so that a change to the key list remounts
 * the chain instead of changing a component's hooks.
 */
export function FieldValues({ children, form, keys }: { children: Render; form: FormStore; keys: readonly string[] }) {
  const schema = useContext(CollectionFormSchemaContext);
  if (keys.length === 0) return children({});
  // formisch has a store for every schema entry, and useField fails on a key without one.
  if (!schema) throw new Error("RenderFields needs the form schema to check condition dependencies");
  for (const key of keys) {
    if (!Object.hasOwn(schema.entries, key)) {
      throw new Error(`Condition depends on ${key}, which the form schema has no field for`);
    }
  }
  return (
    <KeyedValue key={`0:${keys[0]}`} form={form} index={0} keys={keys} values={{}}>
      {children}
    </KeyedValue>
  );
}

function KeyedValue({
  children,
  form,
  index,
  keys,
  values,
}: {
  children: Render;
  form: FormStore;
  index: number;
  keys: readonly string[];
  values: Values;
}) {
  const key = keys[index];
  // No ref: a read-only subscriber must not register an element for focus or validation.
  const field = useField(form, { path: [key] });
  const next = { ...values, [key]: field.input };
  const nextKey = keys[index + 1];
  if (nextKey === undefined) return <FieldValuesResult values={next}>{children}</FieldValuesResult>;
  return (
    <KeyedValue key={`${index + 1}:${nextKey}`} form={form} index={index + 1} keys={keys} values={next}>
      {children}
    </KeyedValue>
  );
}

function FieldValuesResult({ children, values }: { children: Render; values: Values }) {
  return children(values);
}
