import { describe, expect, it } from "vitest";
import { numberInputValue } from "../numberInputValue";

describe("numberInputValue", () => {
  it.each(["42", "-42", "007", "1.50", ".5", "-.5", "1e3", "1E-3", "2.5e+10", "9007199254740993"])(
    "keeps %s, which a number input accepts, as stored",
    (stored) => {
      expect(numberInputValue(stored)).toBe(stored);
    },
  );

  it.each([
    ["+42", "42"],
    ["42.", "42"],
    ["-42.", "-42"],
    ["+1.50", "1.5"],
    ["+.5", "0.5"],
    ["1.e3", "1000"],
    ["+9007199254740993", "9007199254740993"],
    ["+0.1000000000000000000000001", "0.1000000000000000000000001"],
  ])("spells %s as %s, without losing digits", (stored, spelled) => {
    expect(numberInputValue(stored)).toBe(spelled);
  });

  it.each(["0x1F", "42L", "1.5f", ""])("has no spelling for %j", (stored) => {
    expect(numberInputValue(stored)).toBeNull();
  });
});
