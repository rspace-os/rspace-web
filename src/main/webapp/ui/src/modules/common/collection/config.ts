import type { FormStore } from "@formisch/react";
import type { Namespace, ParseKeys, TFunction } from "i18next";
import type { ComponentType, CSSProperties, ReactElement, ReactNode } from "react";
import type Resources from "@/modules/common/i18n/resources";
import type { RelationshipSource } from "@/modules/common/relationship-picker/sources";
import type { RelationshipOption } from "@/modules/common/relationship-picker/types";
import type { ApiV2WriteConstraints } from "@/modules/common/table-list/api-v2/metadataSchemas";
import type { FilterOperator } from "./filterOperators";
import type { RelationshipFilterPicker } from "./relationshipFilterPicker";
import type { RuntimeFieldValueType } from "./runtimeFields";

export type CollectionTranslationKey =
  | { [N in keyof Resources]: `${N}:${ParseKeys<N>}` }[keyof Resources]
  | ParseKeys<"common">;

/**
 * Views `t` as taking a collection key. i18next's overloads infer the result from a literal key, which a value typed as
 * the whole key union defeats (see `lazyT`); the key's own type still checks it. Collection labels take no options.
 */
export function collectionText(t: TFunction<Namespace>): (key: CollectionTranslationKey) => string {
  return t as unknown as (key: string) => string;
}

export type FieldName<TDocument> = Extract<keyof TDocument, string>;

/** A direct field or one field of a configured relationship target. */
export type SearchSelector<TDocument> = FieldName<TDocument> | `${FieldName<TDocument>}.${string}`;

export type SortDirection = "asc" | "desc";

export type SortRule<TDocument> = {
  field: FieldName<TDocument>;
  direction: SortDirection;
};

export type HeaderRendererContext<TDocument> = {
  config: ResolvedCollectionConfig<TDocument>;
  field: ResolvedFieldConfig<TDocument>;
};

/** `TRow` is the row a cell receives, which may carry fewer fields than the document (an API v2 projection). */
export type CellRendererContext<TDocument, TRow = TDocument> = HeaderRendererContext<TDocument> & {
  row: TRow;
  value: TDocument[FieldName<TDocument>];
};

export type HeaderRenderer<TDocument> = (context: HeaderRendererContext<TDocument>) => ReactNode;
export type CellRenderer<TDocument, TRow = TDocument> = (context: CellRendererContext<TDocument, TRow>) => ReactNode;

export type FieldCapabilities = {
  sortable?: boolean;
  filterOperators?: readonly FilterOperator[];
  supportsWildcards?: boolean;
};

export type ResolvedFieldCapabilities = Required<FieldCapabilities>;

export type FieldListConfig<TDocument, TRow = TDocument> = {
  /** Fill the available width, or size to unwrapped cell content. */
  widthMode?: "fill" | "content";
  /** Initial column width in CSS pixels. */
  width?: number;
  /** Smallest user-selected column width in CSS pixels. */
  minWidth?: number;
  maxWidth?: number;
  descriptionKey?: CollectionTranslationKey;
  description?: string;
  renderHeader?: HeaderRenderer<TDocument>;
  renderCell?: CellRenderer<TDocument, TRow>;
  /** Raw source metadata for a locale-sensitive value rendered by the table presentation. */
  valueSource?: FieldValueSource<TDocument>;
  dependencies?: readonly FieldName<TDocument>[];
  /** Layout of this field in item presentations such as cards. */
  item?: {
    /** Stack the label above the value and span the complete item body. */
    fullWidth?: boolean;
  };
};

/** What a condition sees: the declared keys' values, and for a single field its own value. */
export type FieldConditionContext<TDocument> = {
  data: Partial<TDocument>;
  value?: TDocument[FieldName<TDocument>];
};

/**
 * A condition with the form keys it reads. Build one with `dependsOn` so that `when` can read only
 * the declared keys; each key must be a field of the form schema.
 */
export type FieldDependency<TDocument> = {
  readonly keys: readonly string[];
  readonly when: (context: FieldConditionContext<TDocument>) => boolean;
};

/** Option disabling with the form keys it reads; build one with `optionsDependOn`. */
export type OptionsDependency<TDocument> = {
  readonly keys: readonly string[];
  readonly test: (option: SelectOption, data: Partial<TDocument>) => boolean;
};

export type FieldFormConfig<TDocument, TWidget extends string> = {
  descriptionKey?: CollectionTranslationKey;
  description?: string;
  widget?: TWidget;
  width?: CSSProperties["width"];
  condition?: FieldDependency<TDocument>;
};

export type SelectOption =
  | string
  | {
      content?: ReactNode;
      label: string;
      value: string;
    }
  | {
      textValue: string;
      label: ReactElement;
      value: string;
    };

export type SelectFieldFormConfig<TDocument> = FieldFormConfig<TDocument, "select" | "card" | "radio"> & {
  isOptionDisabled?: OptionsDependency<TDocument>;
};

export type RelationshipFieldFormConfig<TDocument> = FieldFormConfig<TDocument, never> & {
  /** Replaces the picker's generic text when browsing with an empty term finds no options. */
  browseEmptyMessageKey?: CollectionTranslationKey;
  /** To-one fields only: receives the picked option on select, and null on clear. */
  onOptionChange?: (option: RelationshipOption | null) => void;
};

export type LabelText = { text: string } | { key: CollectionTranslationKey };

export type RelationshipLabel = { name: string; label: LabelText };

export type FieldValueSource<TDocument> =
  | { kind: "relationshipTarget"; owner: FieldName<TDocument>; targetField: string }
  | { kind: "runtimeField"; responseField: FieldName<TDocument>; id: string };

export type FieldOrigin = {
  kind: "relationshipTarget" | "runtimeField";
  groupLabelKey: CollectionTranslationKey;
  sourceLabel?: string;
  namespace?: string;
  via?: RelationshipLabel;
  runtimeValueType?: RuntimeFieldValueType;
};

type BaseFieldConfig<
  TDocument,
  TFormConfig extends FieldFormConfig<TDocument, string> = FieldFormConfig<TDocument, never>,
  TRow = TDocument,
> = {
  name: FieldName<TDocument>;
  /** Translated label; derived API fields use `derivedLabel` instead. */
  labelKey?: CollectionTranslationKey;
  label?: string;
  derivedLabel?: LabelText;
  required?: boolean;
  nullable?: boolean;
  readOnly?: boolean;
  defaultValue?: unknown;
  writeConstraints?: Readonly<ApiV2WriteConstraints>;
  capabilities?: FieldCapabilities;
  origin?: FieldOrigin;
  filterPicker?: RelationshipFilterPicker;
  list?: false | FieldListConfig<TDocument, TRow>;
  form?: false | TFormConfig;
};

/** Field types whose value is a declared object or list of child fields, edited by an application-owned editor. */
export type StructuredFieldType = "array" | "object";

export type FieldConfig<TDocument, TRow = TDocument> =
  | (BaseFieldConfig<TDocument, FieldFormConfig<TDocument, "text" | "textarea" | "time">, TRow> & {
      type: "text";
      maximumLength?: number;
    })
  | (BaseFieldConfig<TDocument, FieldFormConfig<TDocument, never>, TRow> & {
      type: "number";
    })
  | (BaseFieldConfig<TDocument, FieldFormConfig<TDocument, never>, TRow> & {
      type: "boolean";
    })
  | (BaseFieldConfig<TDocument, FieldFormConfig<TDocument, never>, TRow> & {
      type: "dateTime";
    })
  | (BaseFieldConfig<TDocument, SelectFieldFormConfig<TDocument>, TRow> & {
      type: "select";
      options: readonly SelectOption[];
    })
  | (BaseFieldConfig<TDocument, RelationshipFieldFormConfig<TDocument>, TRow> & {
      type: "relationship";
      relationTo: string;
      hasMany: boolean;
    })
  | (BaseFieldConfig<TDocument, StructuredFieldFormConfig<TDocument>, TRow> & {
      type: StructuredFieldType;
      fields: readonly FieldConfig<Record<string, unknown>>[];
      minRows?: number;
      maxRows?: number;
    });

/** A declared object or array uses an application-owned editor, which receives its child metadata. */
export type StructuredFieldProps<TDocument> = {
  form: FormStore;
  disabled: boolean;
  fieldConfig: Extract<ResolvedFieldConfig<TDocument>, { type: StructuredFieldType }>;
  id: string;
  describedBy: string | undefined;
  invalid: boolean;
};

export type StructuredFieldFormConfig<TDocument> = FieldFormConfig<TDocument, never> & {
  component: ComponentType<StructuredFieldProps<TDocument>>;
};

export type ResolvedFieldConfig<TDocument, TRow = TDocument> = FieldConfig<TDocument, TRow> & {
  capabilities: ResolvedFieldCapabilities;
};

/**
 * `TId` and `TTitle` carry the literal `idField` and `useAsTitle` names. A request always selects
 * these two fields, so `CollectionRow` uses them to state which fields a row always carries. Declare
 * a configuration with `satisfies` rather than a type annotation, because an annotation widens both
 * names back to every field name and the row type then states nothing. `TRow` is the row cell renderers receive.
 */
export type CollectionConfig<
  TDocument,
  TId extends FieldName<TDocument> = FieldName<TDocument>,
  TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TRow = TDocument,
> = {
  slug: string;
  idField: TId;
  defaultSort?: readonly SortRule<TDocument>[];
  useAsTitle: TTitle;
  defaultColumns: readonly FieldName<TDocument>[];
  listSearchableFields?: readonly SearchSelector<TDocument>[];
  pagination?: {
    defaultLimit: number;
    limits: readonly number[];
  };
  labels: {
    singularKey: CollectionTranslationKey;
    pluralKey: CollectionTranslationKey;
    descriptionKey?: CollectionTranslationKey;
  };
  relationshipSources?: Readonly<Record<string, RelationshipSource>>;
  runtimeNamespaces?: readonly string[];
  fields: readonly FieldConfig<TDocument, TRow>[];
};

export type ResolvedCollectionConfig<
  TDocument,
  TId extends FieldName<TDocument> = FieldName<TDocument>,
  TTitle extends FieldName<TDocument> = FieldName<TDocument>,
  TRow = TDocument,
> = Omit<CollectionConfig<TDocument, TId, TTitle, TRow>, "fields"> & {
  fields: readonly ResolvedFieldConfig<TDocument, TRow>[];
  runtimeSources?: readonly RuntimeNamespaceSummary[];
};

export type RuntimeNamespaceSummary = {
  namespace: string;
  via?: RelationshipLabel;
  catalog: string;
  maximumLimit: number;
  filterable: boolean;
  columnSelectable: boolean;
};

/**
 * One row of a collection. A row carries `TAlways` at all times and each other field only when the
 * request projection selected it.
 */
export type CollectionRow<TDocument, TAlways extends FieldName<TDocument>> = Pick<TDocument, TAlways> &
  Partial<Omit<TDocument, TAlways>>;
