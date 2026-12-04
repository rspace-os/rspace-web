import { describe, expect, test } from "vitest";

import {
  CELSIUS,
  FAHRENHEIT,
  KELVIN,
  type TemperatureScale,
  temperatureProblem,
  validateTemperature,
} from "../../Units";

const at = (numericValue: number, unitId: TemperatureScale) => ({ numericValue, unitId });

describe("validateTemperature", () => {
  test.each([
    ["°C", at(-273.15, CELSIUS), at(-273.151, CELSIUS)],
    ["K", at(0, KELVIN), at(-0.001, KELVIN)],
    ["°F", at(-459.67, FAHRENHEIT), at(-459.671, FAHRENHEIT)],
  ])("accepts absolute zero in %s and rejects 0.001 below it", (_, atZero, below) => {
    expect(validateTemperature(atZero).isOk).toBe(true);
    expect(temperatureProblem(below)).toBe("belowAbsoluteZero");
  });

  test("accepts 3 decimal places and rejects 4", () => {
    expect(validateTemperature(at(-80.125, CELSIUS)).isOk).toBe(true);
    expect(temperatureProblem(at(4.1234, CELSIUS))).toBe("tooManyDecimals");
  });

  test.each([Number.NaN, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY])("rejects %s", (value) => {
    expect(temperatureProblem(at(value, CELSIUS))).toBe("invalid");
  });

  test("accepts null", () => {
    expect(validateTemperature(null).isOk).toBe(true);
  });
});
