import { describe, expect, test } from "vitest";

import {
  CELSIUS,
  FAHRENHEIT,
  formatTemperature,
  isValidTemperature,
  KELVIN,
  type TemperatureScale,
  temperatureProblem,
} from "../../Units";

const at = (numericValue: number, unitId: TemperatureScale) => ({ numericValue, unitId });

describe("temperatureProblem", () => {
  test.each([
    ["°C", at(-273.15, CELSIUS), at(-273.151, CELSIUS)],
    ["K", at(0, KELVIN), at(-0.001, KELVIN)],
    ["°F", at(-459.67, FAHRENHEIT), at(-459.671, FAHRENHEIT)],
  ])("accepts absolute zero in %s and rejects 0.001 below it", (_, atZero, below) => {
    expect(temperatureProblem(atZero)).toBeNull();
    expect(temperatureProblem(below)).toBe("belowAbsoluteZero");
  });

  test("accepts 3 decimal places and rejects 4", () => {
    expect(temperatureProblem(at(-80.125, CELSIUS))).toBeNull();
    expect(temperatureProblem(at(4.1234, CELSIUS))).toBe("tooManyDecimals");
  });

  test.each([Number.NaN, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY, 1e23])("rejects %s", (value) => {
    expect(temperatureProblem(at(value, CELSIUS))).toBe("invalid");
  });

  test("accepts the largest whole number DECIMAL(19,3) holds and rejects 1e16", () => {
    expect(temperatureProblem(at(9_999_999_999_999_998, CELSIUS))).toBeNull();
    expect(temperatureProblem(at(1e16, CELSIUS))).toBe("invalid");
  });

  test("treats no temperature as valid", () => {
    expect(isValidTemperature(null)).toBe(true);
  });
});

describe("formatTemperature", () => {
  test.each([
    [-80.5, "-80.5"],
    [-128.3333, "-128.333"],
    [1e21, "1000000000000000000000"],
    [1e-7, "0"],
    [0.0005, "0.001"],
  ])("formats %s as %s", (value, text) => {
    expect(formatTemperature(value)).toBe(text);
  });
});
