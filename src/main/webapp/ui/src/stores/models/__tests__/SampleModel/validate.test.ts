import { describe, expect, test, vi } from "vitest";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { CELSIUS, type Temperature } from "../../../definitions/Units";
import { makeMockSample } from "./mocking";

vi.mock("../../../../common/InvApiService", () => ({ default: {} })); // break import cycle
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: {
      getUnit: () => ({ label: "ml" }),
    },
  }),
}));
describe("method: validate", () => {
  describe("Asserts expiry date.", () => {
    test("Returns false when expiry date is an invalid date.", () => {
      const sample = makeMockSample({
        expiryDate: "2021-13-01",
      });
      expect(sample.validate().isOk).toBe(false);
    });
  });
  describe("Asserts description length.", () => {
    test("Returns true when the description is 2000 characters.", () => {
      const sample = makeMockSample({ description: "x".repeat(2000) });
      sample.currentlyEditableFields.add("description");
      expect(sample.validate().isOk).toBe(true);
    });
    test("Returns false when the description is 2001 characters.", () => {
      const sample = makeMockSample({ description: "x".repeat(2001) });
      sample.currentlyEditableFields.add("description");
      expect(sample.validate().isOk).toBe(false);
    });
  });
  describe("Asserts storage temperatures, naming the bound and the rule broken.", () => {
    setupRealAppI18n();
    const valid: Temperature = { numericValue: 4, unitId: CELSIUS };
    test.each([
      ["min", Number.NaN, "Minimum temperature is invalid."],
      ["min", -273.2, "Minimum temperature is below absolute zero."],
      ["min", 4.1234, "Minimum temperature has more than 3 decimal places."],
      ["max", Number.NaN, "Maximum temperature is invalid."],
      ["max", -273.2, "Maximum temperature is below absolute zero."],
      ["max", 4.1234, "Maximum temperature has more than 3 decimal places."],
    ])("%s of %s", (bound, numericValue, message) => {
      const temperature: Temperature = { numericValue, unitId: CELSIUS };
      const sample = makeMockSample({
        storageTempMin: bound === "min" ? temperature : valid,
        storageTempMax: bound === "max" ? temperature : valid,
      });
      expect(() => sample.validate().elseThrow()).toThrow(message);
    });
    test("Accepts 3 decimal places down to absolute zero.", () => {
      const sample = makeMockSample({
        storageTempMin: { numericValue: -273.15, unitId: CELSIUS },
        storageTempMax: { numericValue: 4.125, unitId: CELSIUS },
      });
      expect(sample.validate().isOk).toBe(true);
    });
  });
});
