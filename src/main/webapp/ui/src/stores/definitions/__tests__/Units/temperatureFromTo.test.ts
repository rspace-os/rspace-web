import Decimal from "decimal.js";
import fc from "fast-check";
import { describe, expect, test } from "vitest";

import { ABSOLUTE_ZERO, CELSIUS, FAHRENHEIT, KELVIN, type TemperatureScale, temperatureFromTo } from "../../Units";

const scale = fc.constantFrom<TemperatureScale>(CELSIUS, KELVIN, FAHRENHEIT);
const threeDecimals = fc.integer({ min: -1_000_000_000, max: 1_000_000_000 }).map((n) => n / 1000);

describe("conversions", () => {
  describe("Simple examples", () => {
    test("0°C = 32°F", () => {
      expect(temperatureFromTo(CELSIUS, FAHRENHEIT, 0)).toBe(32);
    });
    test("0°C = 273.15K", () => {
      expect(temperatureFromTo(CELSIUS, KELVIN, 0)).toBe(273.15);
    });
    test("0K = -273.15°C", () => {
      expect(temperatureFromTo(KELVIN, CELSIUS, 0)).toBe(-273.15);
    });
    test("0K = -459.67°F", () => {
      expect(temperatureFromTo(KELVIN, FAHRENHEIT, 0)).toBe(-459.67);
    });
    test("0°F = -17.778°C", () => {
      expect(temperatureFromTo(FAHRENHEIT, CELSIUS, 0)).toBe(-17.778);
    });
    test("0°F = 255.372K", () => {
      expect(temperatureFromTo(FAHRENHEIT, KELVIN, 0)).toBe(255.372);
    });
    test("-80.5°C = 192.65K, without floating-point residue", () => {
      expect(temperatureFromTo(CELSIUS, KELVIN, -80.5)).toBe(192.65);
    });
  });

  describe("Properties", () => {
    test("a converted value has at most 3 decimal places", () => {
      fc.assert(
        fc.property(scale, scale, threeDecimals, (from, to, value) => {
          expect(new Decimal(temperatureFromTo(from, to, value)).decimalPlaces()).toBeLessThanOrEqual(3);
        }),
      );
    });

    test("°C to K and back is exact", () => {
      fc.assert(
        fc.property(threeDecimals, (value) => {
          expect(temperatureFromTo(KELVIN, CELSIUS, temperatureFromTo(CELSIUS, KELVIN, value))).toBe(value);
          expect(temperatureFromTo(CELSIUS, KELVIN, temperatureFromTo(KELVIN, CELSIUS, value))).toBe(value);
        }),
      );
    });

    test("a value at or above absolute zero never converts to one below it", () => {
      fc.assert(
        fc.property(scale, scale, threeDecimals, (from, to, value) => {
          fc.pre(value >= temperatureFromTo(CELSIUS, from, ABSOLUTE_ZERO));
          expect(temperatureFromTo(from, to, value)).toBeGreaterThanOrEqual(
            temperatureFromTo(CELSIUS, to, ABSOLUTE_ZERO),
          );
        }),
      );
    });
  });
});
