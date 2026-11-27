import { describe, expect, test } from "vitest";

import { CELSIUS, FAHRENHEIT, KELVIN, temperatureFromTo } from "../../Units";

describe("conversions", () => {
  describe("Simple examples", () => {
    test("0°C = 32°F", () => {
      expect(temperatureFromTo(CELSIUS, FAHRENHEIT, 0)).toBe(32);
    });
    test("0°C = 273K", () => {
      expect(temperatureFromTo(CELSIUS, KELVIN, 0)).toBe(273);
    });
    test("0K = -273°C", () => {
      expect(temperatureFromTo(KELVIN, CELSIUS, 0)).toBe(-273);
    });
    test("0K = -459°F, rounding up to stay above absolute zero", () => {
      expect(temperatureFromTo(KELVIN, FAHRENHEIT, 0)).toBe(-459);
    });
    test("0°F = -18°C", () => {
      expect(temperatureFromTo(FAHRENHEIT, CELSIUS, 0)).toBe(-18);
    });
    test("0°F = 255K", () => {
      expect(temperatureFromTo(FAHRENHEIT, KELVIN, 0)).toBe(255);
    });
  });

  test("a valid temperature stays valid after switching scale", () => {
    expect(temperatureFromTo(CELSIUS, FAHRENHEIT, -273.1)).toBe(-459);
  });

  test("an invalid temperature still rounds normally", () => {
    expect(temperatureFromTo(CELSIUS, FAHRENHEIT, -273.5)).toBe(-460);
  });
});
