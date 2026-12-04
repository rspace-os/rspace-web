import { describe, expect, it } from "vitest";
import { amountIsStorable, parseTypedNumber } from "../decimals";

describe("amountIsStorable", () => {
  // Quantities persist in a DECIMAL(19,3) column, so anything finer than 3 decimal places is rejected.
  it("accepts up to three decimal places and rejects finer values", () => {
    expect(amountIsStorable(1)).toBe(true);
    expect(amountIsStorable(0.001)).toBe(true);
    expect(amountIsStorable(2.5)).toBe(true);
    // Binary floating point: 1.001 * 1000 is 1000.9999999999999, so a naive rounding check would
    // wrongly reject a three-decimal amount.
    expect(amountIsStorable(1.001)).toBe(true);
    expect(amountIsStorable(2.002)).toBe(true);
    expect(amountIsStorable(0.007)).toBe(true);
    expect(amountIsStorable(0.0005)).toBe(false);
    expect(amountIsStorable(0.0004)).toBe(false);
    expect(amountIsStorable(Number.NaN)).toBe(false);
    expect(amountIsStorable(Number.POSITIVE_INFINITY)).toBe(false);
  });
});

describe("parseTypedNumber", () => {
  it.each([
    ["", Number.NaN],
    ["-", Number.NaN],
    [".", Number.NaN],
    ["-80.", -80],
    ["4.0", 4],
    ["-0", -0],
    [".5", 0.5],
  ])("parses %j as %s", (raw, value) => {
    expect(parseTypedNumber(raw)).toBe(value);
  });
});
