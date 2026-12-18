import { Temporal } from "@js-temporal/polyfill";
import { describe, expect, it } from "vitest";
import { apiV2SerializeQuery } from "./apiV2SerializeQuery";

describe("apiV2SerializeQuery", () => {
  it("serializes scalars first and deep-object parameters after them", () => {
    expect(
      apiV2SerializeQuery({
        page: { number: 2, size: null, skipped: undefined },
        q: "a b",
        mine: false,
        empty: null,
        missing: undefined,
      }),
    ).toBe("q=a+b&mine=false&empty=null&page[number]=2&page[size]=null");
  });

  it("encodes deep-object keys and values", () => {
    expect(apiV2SerializeQuery({ "a&b": { "c d": "e=f" } })).toBe("a%26b[c%20d]=e%3Df");
  });

  it("serializes a scalar instant as its wire form", () => {
    expect(
      apiV2SerializeQuery({
        start: Temporal.Instant.from("2030-10-07T10:00:00Z"),
        end: Temporal.Instant.from("2030-10-07T11:30:00.5Z"),
      }),
    ).toBe("start=2030-10-07T10%3A00%3A00.000Z&end=2030-10-07T11%3A30%3A00.500Z");
  });

  it("returns an empty string without parameters", () => {
    expect(apiV2SerializeQuery()).toBe("");
  });
});
