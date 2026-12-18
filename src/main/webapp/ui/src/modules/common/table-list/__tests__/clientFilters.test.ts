import { Temporal } from "@js-temporal/polyfill";
import { expect, it } from "vitest";
import type { FilterOperator } from "@/modules/common/collection/filterOperators";
import { parseRsqlExpression, serializeRsqlExpression } from "../rsql";
import type { FilterExpression } from "../types";
import { matchesFilters } from "../utils/clientFilters";
import { config, records, type TestRecord } from "./fixtures/tableList";

const matches = (modifiedAt: unknown, operator: FilterOperator, value: string) =>
  matchesFilters<TestRecord>(
    { ...records[0], modifiedAt } as TestRecord,
    config,
    {
      search: "",
      expression: { kind: "comparison", field: "modifiedAt", operator, value: Temporal.Instant.from(value) },
    },
    "en-US",
  );

it("compares date-time rows to the millisecond", () => {
  expect(matches("2026-08-01T10:00:00.123456Z", "equals", "2026-08-01T10:00:00.123Z")).toBe(true);
  expect(matches("2026-08-01T12:00:00+02:00", "lessThanOrEqual", "2026-08-01T10:00:00Z")).toBe(true);
  expect(matches("2026-08-01T10:00:00Z", "greaterThan", "2026-08-01T10:00:00Z")).toBe(false);
});

it.each([null, undefined, "not a date", "2026-08-01"])("never matches the date-time row %j", (modifiedAt) => {
  for (const operator of ["equals", "greaterThan", "lessThan"] as const)
    expect(matches(modifiedAt, operator, "2026-08-01T10:00:00Z")).toBe(false);
});

it.each<{ operator: FilterOperator; value: string; expectedIds: readonly string[] }>([
  { operator: "equals", value: "2026-08-02T10:00:00Z", expectedIds: ["3"] },
  { operator: "greaterThan", value: "2026-08-01T10:00:00Z", expectedIds: ["2", "3"] },
])(
  "matches the same rows for a $operator date-time filter after an RSQL round-trip",
  ({ operator, value, expectedIds }) => {
    const initial: FilterExpression<TestRecord> = { kind: "comparison", field: "modifiedAt", operator, value };
    const restored = parseRsqlExpression(serializeRsqlExpression(initial), config);
    const ids = (expression: FilterExpression<TestRecord> | null) =>
      records.filter((row) => matchesFilters(row, config, { search: "", expression }, "en-US")).map((row) => row.id);

    expect(ids(initial)).toEqual(expectedIds);
    expect(ids(restored)).toEqual(expectedIds);
  },
);

const titled = (title: string, operator: FilterOperator, value: string | readonly string[]) =>
  matchesFilters<TestRecord>(
    { ...records[0], title },
    config,
    { search: "", expression: { kind: "comparison", field: "title", operator, value } as FilterExpression<TestRecord> },
    "en-US",
  );

it.each([
  { title: "abc", operator: "contains", value: "a.c", matches: false },
  { title: "a(b", operator: "contains", value: "(", matches: true },
  { title: "ALPHA", operator: "contains", value: "lph", matches: true },
  { title: "Alphabet", operator: "matches", value: "al*bet", matches: true },
  { title: "abc", operator: "matches", value: "a.c", matches: false },
  { title: "a(b", operator: "matches", value: "a(*", matches: true },
  { title: "ALPHA", operator: "equals", value: "alpha", matches: true },
  { title: "ALPHA", operator: "notIn", value: ["alpha", "beta"], matches: false },
] as const)("matches $title $operator $value: $matches", ({ title, operator, value, matches }) => {
  expect(titled(title, operator, value)).toBe(matches);
});
