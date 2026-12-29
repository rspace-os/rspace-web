import { describe, expect, it, vi } from "vitest";
import { createDisplayRule } from "@/modules/common/field-rules/displayRule";
import type { FieldModelAttrs } from "../../FieldModel";
import { makeMockSample } from "../SampleModel/mocking";
import { makeMockField } from "./mocking";

vi.mock("../../../../common/InvApiService", () => ({ default: {} }));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    uiStore: { setPageNavigationConfirmation: () => {}, setDirty: () => {} },
    unitStore: { getUnit: () => ({ label: "ml" }), assertValidUnitId: () => {} },
  }),
}));

/** One more than the largest integer a double holds exactly, so `parseFloat` rounds it to ...992. */
const BEYOND_DOUBLE = "9007199254740993";
const SOURCE_KEY = "6f1c2e0a-0000-4000-8000-000000000021";

const sourceAndDependent = (stored: string): Array<FieldModelAttrs> => [
  {
    id: 1,
    globalId: "SF1",
    name: "Batch number",
    type: "number",
    content: stored,
    selectedOptions: null,
    columnIndex: 1,
    attachment: null,
    mandatory: false,
    fieldKey: SOURCE_KEY,
  },
  {
    id: 2,
    globalId: "SF2",
    name: "Batch notes",
    type: "string",
    content: "",
    selectedOptions: null,
    columnIndex: 2,
    attachment: null,
    mandatory: true,
    fieldKey: "6f1c2e0a-0000-4000-8000-000000000022",
    displayRule: createDisplayRule(SOURCE_KEY, "EQUALS", [BEYOND_DOUBLE]),
  },
];

describe("A loaded number beyond double precision", () => {
  it("is read by a display rule as the server sent it, as the server reads it", () => {
    const sample = makeMockSample({ fields: sourceAndDependent(BEYOND_DOUBLE) });
    expect(sample.isFieldHidden(sample.fields[1])).toBe(false);
  });

  it("is saved as the server sent it until it is edited", () => {
    const field = makeMockField({ type: "number", content: BEYOND_DOUBLE });
    expect(field.paramsForBackend).toMatchObject({ content: BEYOND_DOUBLE });
    expect(field.exactContent).toBe(BEYOND_DOUBLE);

    field.setAttributesDirty({ content: "12" });
    expect(field.paramsForBackend).toMatchObject({ content: "12" });
    expect(field.exactContent).toBe("12");
  });
});

describe("A loaded number a number input would show as empty", () => {
  it("is shown in a spelling the input accepts, and saved as the server sent it until it is edited", () => {
    const field = makeMockField({ type: "number", content: "+42." });
    expect(field.inputContent).toBe("42");
    expect(field.exactContent).toBe("+42.");
    expect(field.paramsForBackend).toMatchObject({ content: "+42." });

    field.setAttributesDirty({ content: "43" });
    expect(field.inputContent).toBe("43");
    expect(field.paramsForBackend).toMatchObject({ content: "43" });
  });
});

describe("A loaded number a number input cannot hold", () => {
  it.each(["0x1F", "9007199254740993L"])("is shown and saved as the server sent %s, not as parsed", (stored) => {
    const field = makeMockField({ type: "number", content: stored });
    expect(field.inputContent).toBe(stored);
    expect(field.paramsForBackend).toMatchObject({ content: stored });
  });
});
