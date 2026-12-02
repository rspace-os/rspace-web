import { describe, expect, it } from "vitest";
import { isInstrumentGlobalId, normaliseInstrumentGlobalId } from "../instrumentGlobalId";

describe("instrument global IDs", () => {
  it.each([
    ["IN12", "IN12", true],
    ["in12", "IN12", false],
    [" IN12 ", "IN12", false],
    ["IN012", "IN12", true],
    ["IN0", null, false],
    ["IN-1", null, false],
    ["IN9223372036854775807", "IN9223372036854775807", true],
    ["IN9223372036854775808", null, false],
    ["IN12a", null, false],
    ["12", null, false],
    ["", null, false],
  ])("%j normalises to %j and is strict-valid: %s", (value, normalised, strict) => {
    expect(normaliseInstrumentGlobalId(value)).toBe(normalised);
    expect(isInstrumentGlobalId(value)).toBe(strict);
  });

  it("rejects non-string wire values", () => {
    expect(isInstrumentGlobalId(12)).toBe(false);
    expect(isInstrumentGlobalId(undefined)).toBe(false);
  });
});
