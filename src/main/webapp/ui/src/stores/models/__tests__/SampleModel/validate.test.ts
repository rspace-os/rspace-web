import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import { Optional } from "../../../../util/optional";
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
  describe("Asserts the length of the tags.", () => {
    test.each([
      { label: "18 short tags", values: Array.from({ length: 18 }, (_, i) => `T${i}`), isOk: true },
      { label: "tags of 8000 characters with the comma", values: ["x".repeat(3999), "y".repeat(4000)], isOk: true },
      { label: "tags of 8001 characters with the comma", values: ["x".repeat(4000), "y".repeat(4000)], isOk: false },
    ])("$label: valid is $isOk", ({ values, isOk }) => {
      const sample = makeMockSample();
      runInAction(() => {
        sample.tags = values.map((value) => ({
          value,
          uri: Optional.empty(),
          vocabulary: Optional.empty(),
          version: Optional.empty(),
        }));
      });
      sample.currentlyEditableFields.add("tags");
      expect(sample.validate().isOk).toBe(isOk);
    });
  });
});
