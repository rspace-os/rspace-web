import { describe, expect, it } from "vitest";
import type { ResolvedFieldConfig } from "@/modules/common/collection/config";
import type { FilterExpression } from "../types";
import { normalizeRelationshipFilterValues } from "../utils/relationshipFilterValues";

type Row = { target: unknown; name: unknown };
const capabilities = { sortable: false, filterOperators: [], supportsWildcards: false };
const fields: ResolvedFieldConfig<Row>[] = [
  {
    name: "target",
    derivedLabel: { text: "Target" },
    type: "text",
    capabilities,
    filterPicker: { resource: "instruments", identity: "globalId", globalIdPrefix: "IN" },
  },
  { name: "name", derivedLabel: { text: "Name" }, type: "text", capabilities },
];
const normalize = (expression: FilterExpression<Row>) => normalizeRelationshipFilterValues(expression, { fields });

describe("relationship filter values read from a URL or saved view", () => {
  it("trims, drops empty items and keeps the first alias of each instrument, inside groups too", () => {
    expect(
      normalize({
        kind: "or",
        children: [
          { kind: "comparison", field: "target", operator: "in", value: [" in9 ", "", "IN0009", "IN2", "IN9"] },
          { kind: "comparison", field: "target", operator: "notIn", value: ["IN3", "in3"] },
        ],
      }),
    ).toEqual({
      kind: "or",
      children: [
        { kind: "comparison", field: "target", operator: "in", value: ["in9", "IN2"] },
        { kind: "comparison", field: "target", operator: "notIn", value: ["IN3"] },
      ],
    });
  });

  it("leaves unknown values for request validation and keeps a list that would become empty", () => {
    expect(normalize({ kind: "comparison", field: "target", operator: "in", value: ["XX4", "XX4"] })).toEqual({
      kind: "comparison",
      field: "target",
      operator: "in",
      value: ["XX4"],
    });
    const blank: FilterExpression<Row> = { kind: "comparison", field: "target", operator: "in", value: [" "] };
    expect(normalize(blank)).toBe(blank);
  });

  it("keeps an operand holding a comma whole, so request validation rejects it", () => {
    expect(normalize({ kind: "comparison", field: "target", operator: "in", value: ["IN9,IN2"] })).toEqual({
      kind: "comparison",
      field: "target",
      operator: "in",
      value: ["IN9,IN2"],
    });
  });

  it("leaves fields without a picker unchanged", () => {
    const names: FilterExpression<Row> = { kind: "comparison", field: "name", operator: "in", value: ["a", "a "] };
    expect(normalize(names)).toBe(names);
  });
});
