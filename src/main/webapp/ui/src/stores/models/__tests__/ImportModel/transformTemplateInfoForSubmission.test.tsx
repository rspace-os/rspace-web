import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import { FieldTypes } from "../../FieldTypes";
import ImportModel, { ColumnFieldMap, Fields } from "../../ImportModel";
import { makeMockImportDataUsingExistingTemplate } from "./mocking";

vi.mock("../../../use-stores", () => () => {});
vi.mock("../../../stores/getRootStore", () => ({
  default: () => ({
    authStore: {
      isSynchronizing: true,
    },
  }),
}));
describe("method: transformTemplateInfoForSubmission", () => {
  /*
   * When the user is importing with an existing template, the behaviour of
   * transformTemplateInfoForSubmission is substantially different as rather
   * than submit the entire definition of the new template, it is only
   * necessary to provide sufficient data for the server to identify the
   * selected template.
   */
  describe("When the user is importing with an existing template", () => {
    /*
     * `transformTemplateInfoForSubmission ` is used for submitting the
     * ImportModel to the API and as such MUST be JSON serialisable. Most
     * significantly, this means not having any cyclical memory references, which
     * is verified by demonstrating that a call to JSON.stringify does not throw
     * any errors and returns a valid string.
     */
    test("transformTemplateInfoForSubmission should be JSON serialisable", () => {
      const uploadModel = makeMockImportDataUsingExistingTemplate();
      expect(JSON.stringify(uploadModel.transformTemplateInfoForSubmission())).toEqual(expect.any(String));
    });
    /*
     * Attaching other data MAY be permitted but the id of the selected tempalte is REQUIRED.
     */
    test("transformTemplateInfoForSubmission should return the id of the selected template.", () => {
      const uploadModel = makeMockImportDataUsingExistingTemplate();
      expect(uploadModel.transformTemplateInfoForSubmission()).toEqual(expect.objectContaining({ id: 1 }));
    });
  });

  describe("When the user is creating a new template", () => {
    const customColumn = (model: ImportModel, recordType: "SAMPLES" | "INSTRUMENTS", columnName: string) =>
      new ColumnFieldMap({
        recordType,
        selected: true,
        columnName,
        field: Fields.custom,
        fieldName: columnName,
        fieldType: FieldTypes.plain_text,
        quantityUnitId: null,
        options: null,
        fieldChangeCallback: () => {},
        isNameUnique: (c) => model.isNameUnique(c),
        columnsWithoutBlankValue: [],
        blankColumns: [],
      });
    const templateFields = [
      { name: "First", type: "string" },
      { name: "Second", type: "string" },
    ];

    test("samples: a renamed field keeps its own column's settings", () => {
      const model = new ImportModel("SAMPLES");
      const [first, second] = ["First", "Second"].map((c) => customColumn(model, "SAMPLES", c));
      runInAction(() => {
        model.templateInfo = { name: "items", fields: templateFields } as unknown as ImportModel["templateInfo"];
        model.samplesMappings = [first, second];
      });
      first.setFieldName("Renamed");
      second.setChosenFieldType(FieldTypes.number);

      const { fields } = model.transformTemplateInfoForSubmission() as { fields: Array<unknown> };

      expect(fields).toEqual([
        expect.objectContaining({ name: "Renamed", type: "string" }),
        expect.objectContaining({ name: "Second", type: "number" }),
      ]);
    });

    test("instruments: a renamed field keeps its own column's settings", () => {
      const model = new ImportModel("INSTRUMENTS");
      const [first, second] = ["First", "Second"].map((c) => customColumn(model, "INSTRUMENTS", c));
      runInAction(() => {
        model.instrumentTemplateInfo = {
          name: "items",
          fields: templateFields,
        } as unknown as ImportModel["instrumentTemplateInfo"];
        model.instrumentsMappings = [first, second];
      });
      first.setFieldName("Renamed");
      second.setChosenFieldType(FieldTypes.number);

      const { fields } = model.transformInstrumentTemplateInfoForSubmission();

      expect(fields).toEqual([
        expect.objectContaining({ name: "Renamed", type: "string" }),
        expect.objectContaining({ name: "Second", type: "number" }),
      ]);
    });
  });
});
