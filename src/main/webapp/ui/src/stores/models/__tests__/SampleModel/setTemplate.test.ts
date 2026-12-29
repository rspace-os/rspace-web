import { describe, expect, test, vi } from "vitest";
import { CELSIUS, type Temperature } from "../../../definitions/Units";
import { makeMockTemplate } from "../TemplateModel/mocking";
import { makeMockSample } from "./mocking";

vi.mock("../../../../common/InvApiService", () => ({ default: { query: vi.fn(), get: vi.fn() } }));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    uiStore: { dirty: false },
    unitStore: { getUnit: () => ({ label: "ml" }) },
  }),
}));

const celsius = (numericValue: number): Temperature => ({ numericValue, unitId: CELSIUS });

async function newSampleFromTemplates(
  ...ranges: ReadonlyArray<{ storageTempMin: Temperature | null; storageTempMax: Temperature | null }>
) {
  const sample = makeMockSample({ id: null, globalId: null, name: "" });
  for (const range of ranges) {
    const template = makeMockTemplate(range);
    vi.spyOn(template, "fetchAdditionalInfo").mockResolvedValue(undefined);
    await sample.setTemplate(template);
  }
  return sample;
}

describe("SampleModel.setTemplate storage temperatures", () => {
  test("a template without bounds clears the previous template's bounds", async () => {
    const sample = await newSampleFromTemplates(
      { storageTempMin: celsius(3), storageTempMax: celsius(5) },
      { storageTempMin: null, storageTempMax: null },
    );
    expect(sample.storageTempMin).toBeNull();
    expect(sample.storageTempMax).toBeNull();
  });

  test("a template with one bound clears the other", async () => {
    const sample = await newSampleFromTemplates(
      { storageTempMin: celsius(3), storageTempMax: celsius(5) },
      { storageTempMin: null, storageTempMax: celsius(-20) },
    );
    expect(sample.storageTempMin).toBeNull();
    expect(sample.storageTempMax).toEqual(celsius(-20));
  });
});
