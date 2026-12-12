import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { bootstrapLegacyEditorHarness, loadLegacyEditorScript } from "./legacyEditorTestHarness";

type FieldActionWindow = Window & typeof globalThis & Record<string, unknown>;

describe("documentEdit field actions", () => {
  const legacyWindow = window as FieldActionWindow;

  beforeAll(() => {
    bootstrapLegacyEditorHarness();
    // documentEdit.js starts autosave on ready only for editable documents.
    legacyWindow.canBeEditable = () => false;
    loadLegacyEditorScript("documentEdit.js");
  });

  beforeEach(() => {
    document.body.innerHTML = "";
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("clears a single-selection Choice field and marks it for autosave", () => {
    document.body.innerHTML = `
      <div id="field_7">
        <input type="radio" name="fieldSelectedChoicesFinal_7" value="a" checked>
        <button type="button" data-field-click-action="clearChoiceField" data-field-id="7">Clear selection</button>
        <input type="hidden" name="wasChanged" value="false">
      </div>`;

    document.querySelector("button")?.click();

    expect(document.querySelector("input[type='radio']")).not.toBeChecked();
    expect(document.querySelector("input[name='wasChanged']")).toHaveValue("true");
  });

  it("runs only the fixed field handlers, never another global named by the attribute", () => {
    const otherGlobal = vi.fn();
    legacyWindow.otherGlobal = otherGlobal;
    document.body.innerHTML = '<button data-field-edit-action="otherGlobal" data-field-id="7">x</button>';

    document.querySelector("button")?.click();

    expect(otherGlobal).not.toHaveBeenCalled();
    delete legacyWindow.otherGlobal;
  });

  it("ignores field action attributes inside rendered rich text", () => {
    const editTextField = vi.spyOn(legacyWindow as unknown as { editTextField: () => void }, "editTextField");
    editTextField.mockImplementation(() => undefined);
    document.body.innerHTML = `
      <div class="textFieldViewModeDiv">
        <button data-field-edit-action="editTextField" data-field-id="7">from saved text</button>
      </div>
      <button id="appControl" data-field-edit-action="editTextField" data-field-id="8">edit</button>`;

    document.querySelector<HTMLButtonElement>(".textFieldViewModeDiv button")?.click();
    expect(editTextField).not.toHaveBeenCalled();

    document.querySelector<HTMLButtonElement>("#appControl")?.click();
    expect(editTextField).toHaveBeenCalledWith(8);
  });
});
