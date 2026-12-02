import { createContext } from "react";
import type * as v from "valibot";

type ObjectMessage = v.ErrorMessage<v.ObjectIssue> | undefined;

/**
 * The object schemas whose `entries` name every form field. Variant and intersect roots are
 * unsupported.
 */
export type CollectionFormSchema =
  | v.ObjectSchema<v.ObjectEntries, ObjectMessage>
  | v.LooseObjectSchema<v.ObjectEntries, v.ErrorMessage<v.LooseObjectIssue> | undefined>
  | v.StrictObjectSchema<v.ObjectEntries, v.ErrorMessage<v.StrictObjectIssue> | undefined>;

declare const boundToForm: unique symbol;

/** The schema a form store was created from, as `useCollectionForm` returns it. */
export type BoundFormSchema<
  TSchema extends { readonly entries: v.ObjectEntries } = { readonly entries: v.ObjectEntries },
> = TSchema & { readonly [boundToForm]: true };

export const CollectionFormSchemaContext = createContext<BoundFormSchema | null>(null);
