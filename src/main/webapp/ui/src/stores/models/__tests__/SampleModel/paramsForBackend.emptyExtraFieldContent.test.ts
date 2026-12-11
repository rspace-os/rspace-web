import { describe, expect, test, vi } from "vitest";
import { makeMockSample } from "./mocking";

vi.mock("../../../use-stores", () => () => {});
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: {
      getUnit: () => ({ label: "ml" }),
    },
  }),
}));

function sentContent(contentAttrs: { content?: string | null }, edit?: string) {
  const sample = makeMockSample({
    extraFields: [
      {
        id: 1,
        globalId: null,
        name: "Volume",
        type: "number",
        parentGlobalId: "SA1",
        lastModified: null,
        ...contentAttrs,
      },
    ],
  });
  sample.currentlyEditableFields.add("extraFields");
  if (edit !== undefined) sample.extraFields[0].setAttributesDirty({ content: edit });
  const params = sample.paramsForBackend as { extraFields: Array<{ content: unknown }> };
  return params.extraFields[0].content;
}

describe("paramsForBackend and extra fields loaded without content", () => {
  test.each([{ content: null }, {}])("leaves untouched content %j unchanged", (contentAttrs) => {
    expect(sentContent(contentAttrs)).toBeNull();
  });

  test("sends content typed into such a field", () => {
    expect(sentContent({ content: null }, "5")).toEqual("5");
  });

  test("sends an explicit clear of stored content", () => {
    expect(sentContent({ content: "5" }, "")).toEqual("");
  });
});
