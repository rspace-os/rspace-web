import { expect, it } from "vitest";
import type { FilterOperator } from "@/modules/common/collection/filterOperators";
import { valueForOperator } from "../utils/filterDrafts";

it.each<{ from: FilterOperator; to: FilterOperator; value: string | readonly string[]; expected: unknown }>([
  { from: "equals", to: "in", value: "v", expected: ["v"] },
  { from: "in", to: "equals", value: ["a", "b"], expected: "a" },
  { from: "contains", to: "exists", value: "v", expected: "true" },
  { from: "exists", to: "in", value: "false", expected: [] },
  { from: "exists", to: "equals", value: "false", expected: "" },
  { from: "equals", to: "in", value: "  ", expected: [] },
])("carries a $from value of $value to $to as $expected", ({ from, to, value, expected }) => {
  expect(valueForOperator(value, from, to)).toEqual(expected);
});
