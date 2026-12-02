import { describe, expect, it } from "vitest";
import { formatRelationshipValues, parseRelationshipValues } from "../relationshipValues";
import type { RelationshipSource } from "../sources";

const instruments: RelationshipSource = {
  id: "instruments",
  globalIdPrefix: "IN",
  ownsValue: (value) => /^IN\d+$/i.test(value),
  normalizeValue: (value) => value.toUpperCase(),
  search: async () => [],
  toOption: () => {
    throw new Error("unused");
  },
};

describe("parseRelationshipValues", () => {
  it.each([
    ["an empty value", "", []],
    ["whitespace and empty items", " IN1 ,, IN2 ,", ["IN1", "IN2"]],
    ["an exact duplicate", "IN1,IN1", ["IN1"]],
    ["an alias the owning source normalises to the same value", "IN1,in1", ["IN1"]],
    ["unowned values compared as written", "x,X,x", ["x", "X"]],
  ])("handles %s", (_name, value, expected) => {
    expect(parseRelationshipValues(value, [instruments])).toEqual(expected);
  });
});

it("formatRelationshipValues joins values with commas", () => {
  expect(formatRelationshipValues(["IN1", "IN2"])).toBe("IN1,IN2");
});
