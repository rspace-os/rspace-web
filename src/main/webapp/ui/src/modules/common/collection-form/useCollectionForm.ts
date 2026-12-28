import { type FormConfig, type FormStore, useForm } from "@formisch/react";
import { useState } from "react";
import type { BoundFormSchema, CollectionFormSchema } from "./collectionFormSchema";

/**
 * Creates the form store and returns it with the schema it was created from. formisch builds its
 * stores once, so a later schema passed here is ignored, and conditions are checked against the
 * schema the stores came from.
 */
export function useCollectionForm<TSchema extends CollectionFormSchema>(
  config: FormConfig<TSchema>,
): { form: FormStore<TSchema>; schema: BoundFormSchema<TSchema> } {
  const [schema] = useState(() => config.schema as BoundFormSchema<TSchema>);
  const form = useForm({ ...config, schema });
  return { form, schema };
}
