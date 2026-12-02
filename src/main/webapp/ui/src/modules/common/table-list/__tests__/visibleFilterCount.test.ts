import { describe, expect, it } from "vitest";
import type { FilterExpression, TableListFeatures } from "../types";
import { visibleFilterCount } from "../utils/filterDrafts";

type Row = { title: string; owner: string };

const rule = (field: keyof Row): FilterExpression<Row> => ({
  kind: "comparison",
  field,
  operator: "contains",
  value: "x",
});

const filtering = (expression: FilterExpression<Row> | null): TableListFeatures<Row>["filtering"] => ({
  value: { search: "", expression },
  onChange: () => undefined,
});

describe("visibleFilterCount", () => {
  it.each<[string, TableListFeatures<Row>["filtering"], number]>([
    ["filtering is off", false, 0],
    ["there is no expression", filtering(null), 0],
    ["one rule", filtering(rule("title")), 1],
    [
      "nested groups count once",
      filtering({ kind: "and", children: [rule("title"), { kind: "or", children: [rule("owner"), rule("title")] }] }),
      2,
    ],
  ])("counts %s", (_case, features, expected) => {
    expect(visibleFilterCount(features)).toBe(expected);
  });
});
