import type { FieldStore, FormSchema, FormStore } from "@formisch/react";
import type {
  CollectionTranslationKey,
  FieldDependency,
  ResolvedFieldConfig,
} from "@/modules/common/collection/config";
import type { RelationshipSource } from "@/modules/common/relationship-picker/sources";
import type { RelationshipOptionAvailability, RelationshipOptions } from "@/modules/common/relationship-picker/types";
import type { BoundFormSchema } from "./collectionFormSchema";

/** Pickable relationship targets, keyed by the `relationTo` a relationship field declares. */
export type RelationshipSources = Readonly<Record<string, RelationshipSource>>;

export type {
  RelationshipOption,
  RelationshipOptionAvailabilitySource,
  RelationshipOptions,
  ToOneRelationshipValue,
  UnavailableRelationshipOption,
} from "@/modules/common/relationship-picker/types";

/**
 * `stacked` puts each label above its control. `inline` stacks in narrow
 * containers, then uses a shared 12rem label column with descriptions and
 * errors beneath the controls. Inline expects a flat field list.
 */
export type FieldLayout = "stacked" | "inline";

/**
 * `comfortable` is the page default. `compact` tightens the gaps so a form fits a
 * constrained surface such as a popover, without changing any control's own size.
 */
export type FieldDensity = "comfortable" | "compact";

/**
 * Decides whether a section or row is shown, from the values of its declared keys; build it with
 * `dependsOn`. A hidden group keeps its values; only its controls are removed. A single field uses
 * `form.condition` on its own config instead.
 */
export type GroupCondition<TDocument> = FieldDependency<TDocument>;

export type SectionFieldConfig<TDocument> = {
  type: "section";
  labelKey: CollectionTranslationKey;
  fields: readonly FormFieldConfig<TDocument>[];
  variant?: "card" | "transparent";
  condition?: GroupCondition<TDocument>;
};

export type RowFieldConfig<TDocument> = {
  type: "row";
  fields: readonly ResolvedFieldConfig<TDocument>[];
  condition?: GroupCondition<TDocument>;
};

export type FormFieldConfig<TDocument> =
  | ResolvedFieldConfig<TDocument>
  | RowFieldConfig<TDocument>
  | SectionFieldConfig<TDocument>;

export type RenderFieldsProps<TDocument extends Record<string, unknown>> = {
  fields: readonly FormFieldConfig<TDocument>[];
  form: FormStore;
  relationshipOptionAvailability?: RelationshipOptionAvailability;
  relationshipOptions?: RelationshipOptions;
  /** Searchable sources for relationship fields; without one, a field offers `relationshipOptions`. */
  relationshipSources?: RelationshipSources;
  disabled?: boolean;
  layout?: FieldLayout;
  density?: FieldDensity;
  className?: string;
  /**
   * The schema `useCollectionForm` returned with `form`. Required when a condition declares keys,
   * which are checked against it; nested sections and rows inherit it.
   */
  schema?: BoundFormSchema;
};

/** What a section or row hands on to the RenderFields it nests. */
export type NestedFieldsProps = Required<
  Pick<
    RenderFieldsProps<Record<string, unknown>>,
    "form" | "relationshipOptionAvailability" | "relationshipOptions" | "relationshipSources" | "disabled" | "density"
  >
>;

export type FieldRendererProps<
  TDocument extends Record<string, unknown>,
  TType extends ResolvedFieldConfig<TDocument>["type"],
> = {
  disabled: boolean;
  fieldConfig: Extract<ResolvedFieldConfig<TDocument>, { type: TType }>;
  form: FormStore;
  layout?: FieldLayout;
  relationshipOptionAvailability: RelationshipOptionAvailability;
  relationshipOptions: RelationshipOptions;
  relationshipSources: RelationshipSources;
};

export type ControlProps<
  TDocument,
  TType extends ResolvedFieldConfig<TDocument>["type"] = ResolvedFieldConfig<TDocument>["type"],
> = {
  describedBy: string | undefined;
  disabled: boolean;
  fieldApi: FieldStore<FormSchema, [string]>;
  fieldConfig: Extract<ResolvedFieldConfig<TDocument>, { type: TType }>;
  id: string;
  invalid: boolean;
  label: string;
  relationshipOptionAvailability: RelationshipOptionAvailability;
  relationshipOptions: RelationshipOptions;
  relationshipSources: RelationshipSources;
};
