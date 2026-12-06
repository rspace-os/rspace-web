import type { FieldConfig, ResolvedFieldCapabilities } from "./config";
import type { FilterOperator } from "./filterOperators";
import type { RuntimeFieldValueType } from "./runtimeFields";

export type FieldType = FieldConfig<never>["type"];

/** How a value is shown read-only in the viewer's language: numbers, instants, calendar dates and wall-clock times. */
export type DisplayFormat = "number" | "dateTime" | "date" | "time";

type FieldTypeRules = {
  /** Defaults a field config may narrow; operators outside this list are incompatible. */
  capabilities: ResolvedFieldCapabilities;
  /** Whether a field config may turn wildcards on, and whether it may be a list search field. */
  textual: boolean;
  /** Absent shows the value as it is. */
  displayFormat?: DisplayFormat;
};

const commonOperators: readonly FilterOperator[] = ["equals", "notEquals", "in", "notIn", "exists"];

/** Field-type rules shared by tables and forms. */
export const fieldTypeRules: Readonly<Record<FieldType, FieldTypeRules>> = {
  text: {
    capabilities: {
      sortable: true,
      filterOperators: [...commonOperators, "contains", "matches"],
      supportsWildcards: true,
    },
    textual: true,
  },
  number: {
    capabilities: {
      sortable: true,
      filterOperators: [...commonOperators, "greaterThan", "greaterThanOrEqual", "lessThan", "lessThanOrEqual"],
      supportsWildcards: false,
    },
    textual: false,
    displayFormat: "number",
  },
  boolean: {
    capabilities: { sortable: true, filterOperators: ["equals", "notEquals", "exists"], supportsWildcards: false },
    textual: false,
  },
  dateTime: {
    capabilities: {
      sortable: true,
      filterOperators: [
        "equals",
        "notEquals",
        "exists",
        "greaterThan",
        "greaterThanOrEqual",
        "lessThan",
        "lessThanOrEqual",
      ],
      supportsWildcards: false,
    },
    textual: false,
    displayFormat: "dateTime",
  },
  select: {
    capabilities: {
      sortable: true,
      filterOperators: [...commonOperators, "contains", "matches"],
      supportsWildcards: false,
    },
    textual: true,
  },
  array: { capabilities: { sortable: false, filterOperators: [], supportsWildcards: false }, textual: false },
  object: { capabilities: { sortable: false, filterOperators: [], supportsWildcards: false }, textual: false },
  relationship: {
    capabilities: { sortable: false, filterOperators: commonOperators, supportsWildcards: false },
    textual: false,
  },
};

type RuntimeFieldTypeRules = {
  /** The field type of a definition without options; a definition with options is always a `select`. */
  fieldType: "text" | "number";
  /** Replaces the field type's input where the field type allows it. */
  inputType?: "date" | "time";
  /** Used only when the field type has no display format of its own. */
  displayFormat?: DisplayFormat;
};

/** Runtime (custom) field value type rules shared by tables and forms. */
export const runtimeFieldTypeRules: Readonly<Record<RuntimeFieldValueType, RuntimeFieldTypeRules>> = {
  text: { fieldType: "text" },
  number: { fieldType: "number" },
  date: { fieldType: "text", inputType: "date", displayFormat: "date" },
  time: { fieldType: "text", inputType: "time", displayFormat: "time" },
  radio: { fieldType: "text" },
  choice: { fieldType: "text" },
};

export function isFilterOperatorCompatible(type: FieldType, operator: FilterOperator): boolean {
  return fieldTypeRules[type].capabilities.filterOperators.includes(operator);
}
