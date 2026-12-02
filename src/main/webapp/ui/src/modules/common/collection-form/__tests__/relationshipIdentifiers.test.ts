import { describe, expect, test } from "vitest";
import { relationshipIdentifiers } from "../field-types/relationshipIdentifiers";

describe("relationshipIdentifiers", () => {
  test.each<[string, unknown, readonly (string | number)[]]>([
    ["a string", "IT1", ["IT1"]],
    ["a number", 7, [7]],
    ["a global ID", { globalId: "IT1" }, ["IT1"]],
    ["a value", { value: 7 }, [7]],
    ["a nested ID", { value: { id: "7" } }, ["7"]],
    ["null", null, []],
    ["junk", true, []],
    ["an empty object", {}, []],
    ["a malformed value beside a valid global ID", { globalId: "IT1", value: {} }, ["IT1"]],
    ["a malformed global ID beside a valid value", { globalId: 5, value: 7 }, [7]],
    ["both members, global ID first", { value: 7, globalId: "IT1" }, ["IT1", 7]],
    ["extra keys", { globalId: "IT1", value: { id: 7, name: "Scope" }, relationTo: "instruments" }, ["IT1", 7]],
  ])("reads %s", (_, value, expected) => {
    expect(relationshipIdentifiers(value)).toEqual(expected);
  });
});
