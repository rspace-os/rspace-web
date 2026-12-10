/*
 * Runs the document page's own legacy scripts (documentView.js and
 * documentEdit.js, with the page's jQuery and select2) against field rows as
 * structuredDocumentMainPanel.jsp renders them, to check that the two paths
 * that reload field data keep picklist and choice answers, their dependents
 * and the Sign calculation in step. EditorFieldJspRenderingTest checks the
 * JSP markup these rows copy.
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeAll, beforeEach, describe, expect, test, vi } from "vitest";
import { createTestI18n } from "@/__tests__/helpers/createTestI18n";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";
import { server } from "@/__tests__/mswServer";
import { createDisplayRule, serializeDisplayRule } from "@/modules/common/field-rules/displayRule";
import commonEn from "@/modules/common/i18n/locales/en-US/common.json";
import { createLegacyFieldDisplay, TYPING_PAUSE_MS } from "../legacyFieldDisplay";

const WEBAPP = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../../../..");
const HAZARD_KEY = "6f1c2e0a-0000-4000-8000-000000000011";
const showWhenYes = serializeDisplayRule(createDisplayRule(HAZARD_KEY, "IS_ANY_OF", ["Yes"]));
const CONTROLS_KEY = "6f1c2e0a-0000-4000-8000-000000000013";
const showWhenControls = serializeDisplayRule(createDisplayRule(CONTROLS_KEY, "HAS_VALUE", []));
const showWhenGloves = serializeDisplayRule(createDisplayRule(CONTROLS_KEY, "IS_ANY_OF", ["Gloves"]));
const REMOVED_CHOICE = "fieldSelectedChoicesFinal_13=Removed";

type LegacyPage = Window & {
  $: JQueryStatic;
  updateFieldsContentFromServer: (force: boolean) => PromiseLike<unknown>;
  _updateAutosavedFields: (
    fields: Array<{ id: number; fieldData: string; choiceOptionSelectedAsList?: Array<string> }>,
  ) => void;
  checkAndMarkField: (control: Element) => void;
  numberFieldInput: (control: Element) => void;
  checkAndMarkNumber: (control: Element) => void;
  _autosavePickList: ($field: JQuery) => PromiseLike<unknown>;
  cancelAutosavedEdits: () => void;
  saveStructuredDocument: (close: boolean, unlock: boolean) => void;
};
const legacy = window as unknown as LegacyPage;
const renderToolbar = vi.fn();

function runScript(relativePath: string) {
  // run as a classic script in the global context, as the browser would: its functions become globals
  const filename = path.join(WEBAPP, relativePath);
  runLegacyScript(fs.readFileSync(filename, "utf8"));
}

beforeAll(() => {
  runScript("scripts/bower_components/jquery/dist/jquery.min.js");
  runScript("scripts/bower_components/select2/dist/js/select2.min.js");
  // the pages' ready handlers set up dialogs and toolbars this test does not need
  legacy.$.fn.ready = function ready() {
    return this;
  };
  Object.assign(window, {
    RS: {
      blockPage: () => {},
      unblockPage: () => {},
      msg: (key: string) => key,
      confirm: () => {},
      escapeHtml: (text: string) => legacy.$("<div>").text(text).html(),
    },
    createURL: (url: string) => url,
    renderToolbar,
    // the user confirms every dialog
    apprise: (_message: string, _options?: unknown, onConfirm?: () => void) => onConfirm?.(),
    recordId: "552",
    editable: "EDIT_MODE",
    renameDocumentBeforeSaving: () => undefined,
    displayStatus: () => {},
    fromNotebook: false,
    settingsKey: "",
  });
  runScript("scripts/pages/workspace/editor/documentView.js");
  runScript("scripts/pages/workspace/editor/documentEdit.js");
});

/**
 * A picklist "Hazard?" whose "Yes" shows the mandatory, empty "Hazard permit",
 * and a choice field "Controls" whose stored value "Removed" is no longer an
 * option, with "Controls note" shown while it has a value and "Gloves note"
 * while it includes Gloves.
 */
async function renderPage(storedAnswer: string) {
  // as pickListField.jsp renders it, unless the stored answer is an option
  const placeholder = storedAnswer !== "Yes" && storedAnswer !== "No";
  document.body.innerHTML = `
    <input type="hidden" id="lastModificationRecord" value="0">
    <table>
      <tr id="field_11" name="picklist" class="field" data-field-id="11" data-field-key="${HAZARD_KEY}"
          data-field-type="RADIO" data-field-name="Hazard?" data-field-value="${storedAnswer}">
        <td><select id="11" class="formPickList 11"${placeholder ? ' data-placeholder="Select an option"' : ""}>
          ${placeholder ? '<option value="" selected></option>' : ""}
          <option class="radioLi 11" value="Yes"${storedAnswer === "Yes" ? " selected" : ""}>Yes</option>
          <option class="radioLi 11" value="No"${storedAnswer === "No" ? " selected" : ""}>No</option>
        </select><input type="hidden" name="fieldId" value="11"><p id="radioText_11">${storedAnswer}</p></td>
      </tr>
      <tr id="field_13" name="choice" class="field" data-field-id="13" data-field-key="${CONTROLS_KEY}"
          data-field-type="CHOICE" data-field-name="Controls" data-field-value="${REMOVED_CHOICE}">
        <td><input type="checkbox" class="13" id="13" name="fieldSelectedChoicesFinal_13" value="Gloves">
          <input type="hidden" name="fieldId" value="13"><p id="choiceText_13">Removed</p></td>
      </tr>
      <tr id="field_15" name="string" class="field" data-field-id="15" data-field-type="STRING"
          data-field-name="Gloves note" data-display-rule='${showWhenGloves}'>
        <td><input class="inputField 15" id="15" name="fieldData" value=""><p id="plainText_15"></p></td>
      </tr>
      <tr id="field_14" name="string" class="field" data-field-id="14" data-field-type="STRING"
          data-field-name="Controls note" data-display-rule='${showWhenControls}'>
        <td><input class="inputField 14" id="14" name="fieldData" value=""><p id="plainText_14"></p></td>
      </tr>
      <tr id="field_12" name="string" class="field" data-field-id="12" data-field-type="STRING"
          data-field-name="Hazard permit" data-display-rule='${showWhenYes}'>
        <td><input class="inputField 12" id="12" name="fieldData" value=""><p id="plainText_12"></p></td>
      </tr>
    </table>`;
  const display = createLegacyFieldDisplay(await createTestI18n({ common: commonEn }, "common"));
  Object.assign(window, { elnFieldDisplay: display });
  display.refresh();
}

const pickList = () => document.getElementById("11") as HTMLSelectElement;
const permitRow = () => document.getElementById("field_12");
const controlsNoteRow = () => document.getElementById("field_14");
const glovesNoteRow = () => document.getElementById("field_15");
const glovesBox = () => document.getElementById("13") as HTMLInputElement;

function serveUpdatedFields(answer: string) {
  server.use(
    http.get("*/workspace/editor/structuredDocument/ajax/getUpdatedFields", () =>
      HttpResponse.json({
        data: [
          { id: 11, type: "RADIO", fieldData: answer, mandatoryStateSatisfied: true },
          { id: 12, type: "STRING", fieldData: "", mandatoryStateSatisfied: false },
          {
            id: 13,
            type: "CHOICE",
            fieldData: REMOVED_CHOICE,
            choiceOptionSelectedAsList: ["Removed"],
            choiceOptionSelectedAsString: "Removed",
            mandatoryStateSatisfied: true,
          },
        ],
      }),
    ),
  );
}

beforeEach(() => {
  renderToolbar.mockClear();
});

afterEach(() => {
  window.elnFieldDisplay?.dispose();
  document.body.innerHTML = "";
});

describe("reloading field data from the server (_updateFields)", () => {
  test("an empty picklist reloaded as Yes reveals the empty mandatory field and blocks Sign", async () => {
    await renderPage("");
    expect(permitRow()).not.toBeVisible();
    serveUpdatedFields("Yes");

    await legacy.updateFieldsContentFromServer(true);

    expect(pickList()).toHaveValue("Yes");
    expect(permitRow()).toBeVisible();
    expect(renderToolbar).toHaveBeenLastCalledWith({ canSign: false });
  });

  test("a picklist the user had picked from, reloaded as No, hides it again and allows Sign", async () => {
    await renderPage("Yes");
    // the user picks Yes; the JSP's inline onchange calls checkAndMarkField (jsdom runs inline
    // handlers in its own global, where the scripts' functions are not visible)
    legacy.$("#11").val("Yes");
    legacy.checkAndMarkField(pickList());
    expect(permitRow()).toBeVisible();
    serveUpdatedFields("No");

    await legacy.updateFieldsContentFromServer(true);

    expect(pickList()).toHaveValue("No");
    expect(permitRow()).not.toBeVisible();
    expect(renderToolbar).toHaveBeenLastCalledWith({ canSign: true });
  });

  test("a choice field the user had changed, reloaded with a value no longer offered, counts that value again", async () => {
    await renderPage("");
    expect(controlsNoteRow()).toBeVisible();
    // the user checks and unchecks Gloves: autosave would store no options
    legacy.checkAndMarkField(document.getElementById("13") as HTMLInputElement);
    expect(controlsNoteRow()).not.toBeVisible();
    serveUpdatedFields("");

    await legacy.updateFieldsContentFromServer(true);

    expect(controlsNoteRow()).toBeVisible();
  });
});

describe("picking from a picklist without an answer among its options, with select2", () => {
  test.each([
    ["no stored answer", ""],
    ["a stored answer no longer offered", "Retired"],
  ])(
    "with %s, shows the placeholder, offers only the options, and picking the first reveals its dependent",
    async (_, storedAnswer) => {
      await renderPage(storedAnswer);
      expect(permitRow()).not.toBeVisible();
      const $select = legacy.$("#11") as JQuery & { select2: (method?: "open") => JQuery };
      // stands in for the JSP's inline onchange, which jsdom cannot run (see above)
      $select.on("change", (event) => legacy.checkAndMarkField(event.target));
      // as pickListField.jsp initialises it
      $select.select2();
      expect(document.querySelector(".select2-selection__rendered")).toHaveTextContent("Select an option");

      $select.select2("open");
      const offered = Array.from(document.querySelectorAll(".select2-results__option"));
      expect(offered.map((option) => option.textContent)).toEqual(["Yes", "No"]);
      legacy.$(offered[0]).trigger("mouseup");

      expect(pickList()).toHaveValue("Yes");
      expect(document.querySelector(".select2-selection__rendered")).toHaveTextContent("Yes");
      expect(permitRow()).toBeVisible();
    },
  );
});

describe("autosaving a picklist (_autosavePickList)", () => {
  test("stores no data while an empty picklist shows its placeholder, and the first option once picked", async () => {
    const saved: Array<string | null> = [];
    server.use(
      http.post("*/workspace/editor/structuredDocument/ajax/autosaveField", async ({ request }) => {
        saved.push(new URLSearchParams(await request.text()).get("dataValue"));
        return HttpResponse.json({ data: true });
      }),
    );
    await renderPage("");
    expect(pickList()).toHaveValue("");
    await legacy._autosavePickList(legacy.$("#field_11"));

    legacy.$("#11").val("Yes");
    legacy.checkAndMarkField(pickList());
    expect(permitRow()).toBeVisible();
    await legacy._autosavePickList(legacy.$("#field_11"));

    expect(saved).toEqual(["", "Yes"]);
  });
});

describe("restoring autosaved data on load (_updateAutosavedFields)", () => {
  test("an autosaved Yes over an empty picklist reveals the dependent", async () => {
    await renderPage("");

    legacy._updateAutosavedFields([{ id: 11, fieldData: "Yes" }]);

    expect(pickList()).toHaveValue("Yes");
    expect(permitRow()).toBeVisible();
  });

  test("an autosaved No over a saved Yes hides the dependent", async () => {
    await renderPage("Yes");
    expect(permitRow()).toBeVisible();

    legacy._updateAutosavedFields([{ id: 11, fieldData: "No" }]);

    expect(pickList()).toHaveValue("No");
    expect(permitRow()).not.toBeVisible();
  });

  test("an autosaved choice restores its checkboxes and counts as the stored value", async () => {
    await renderPage("");
    expect(glovesNoteRow()).not.toBeVisible();

    legacy._updateAutosavedFields([
      { id: 13, fieldData: "fieldSelectedChoicesFinal_13=Gloves", choiceOptionSelectedAsList: ["Gloves"] },
    ]);

    expect(glovesBox()).toBeChecked();
    expect(glovesNoteRow()).toBeVisible();
    expect(controlsNoteRow()).toBeVisible();
  });

  test("an autosaved empty choice over a stored value no longer offered hides what needs a value", async () => {
    await renderPage("");
    glovesBox().checked = true;
    expect(controlsNoteRow()).toBeVisible();

    legacy._updateAutosavedFields([{ id: 13, fieldData: "", choiceOptionSelectedAsList: [] }]);

    expect(glovesBox()).not.toBeChecked();
    expect(controlsNoteRow()).not.toBeVisible();
  });
});

describe("restoring autosaved text and number data (_updateAutosavedFields)", () => {
  test("shows markup-shaped text literally, creating no elements", async () => {
    await renderPage("");
    const markup = '<img src="x" onerror="window.injected = true">';

    legacy._updateAutosavedFields([{ id: 15, fieldData: markup }]);

    const shown = document.getElementById("plainText_15") as HTMLElement;
    expect(shown).toHaveTextContent(markup);
    expect(shown.childElementCount).toBe(0);
    expect(document.getElementById("15")).toHaveValue(markup);
  });
});

describe("a number source", () => {
  const DOSE_KEY = "6f1c2e0a-0000-4000-8000-000000000021";
  const showWhenOver5 = serializeDisplayRule(createDisplayRule(DOSE_KEY, "GREATER_THAN", ["5"]));
  const dose = () => document.getElementById("21") as HTMLInputElement;
  const reason = () => document.getElementById("22") as HTMLInputElement;
  const reasonRow = () => document.getElementById("field_22");
  const region = () => document.querySelector('[role="status"]');

  /** "Dose", stored as `stored`, and the mandatory "High dose reason", shown while Dose is over 5. */
  async function renderDosePage(stored: string) {
    // as numberField.jsp and stringField.jsp render them
    document.body.innerHTML = `
      <input type="hidden" id="lastModificationRecord" value="0">
      <table>
        <tr id="field_21" name="number" class="field" data-field-id="21" data-field-key="${DOSE_KEY}"
            data-field-type="NUMBER" data-field-source-kind="NUMBER" data-field-name="Dose" data-field-value="${stored}">
          <td><input id="21" class="inputField 21" name="fieldData" type="text" value="${stored}">
            <p class="plainTextField 21 singleLineFieldInDocViewMode" id="plainText_21">${stored}</p>
            <input type="hidden" name="wasChanged" value="false"><input type="hidden" name="lastValue" value="${stored}">
            <input type="hidden" name="minValue" value=""><input type="hidden" name="maxValue" value="">
            <input type="hidden" name="fieldId" value="21"></td>
        </tr>
        <tr id="field_22" name="string" class="field" data-field-id="22" data-field-type="STRING"
            data-field-source-kind="TEXT" data-field-name="High dose reason" data-display-rule='${showWhenOver5}'
            data-field-value="">
          <td><input id="22" class="inputField 22" name="fieldData" type="text" value="">
            <p class="plainTextField 22 singleLineFieldInDocViewMode" id="plainText_22"></p>
            <input type="hidden" name="wasChanged" value="false">
            <input type="hidden" name="fieldId" value="22"></td>
        </tr>
      </table>`;
    Object.assign(window, {
      elnFieldDisplay: createLegacyFieldDisplay(await createTestI18n({ common: commonEn }, "common")),
    });
    window.elnFieldDisplay.refresh();
  }

  /** Types into Dose, which keeps focus; the JSP's inline oninput calls numberFieldInput. */
  function typeDose(value: string) {
    dose().focus();
    dose().value = value;
    legacy.numberFieldInput(dose());
  }

  function serveDose(value: string) {
    server.use(
      http.get("*/workspace/editor/structuredDocument/ajax/getUpdatedFields", () =>
        HttpResponse.json({
          data: [
            { id: 21, type: "NUMBER", fieldData: value, mandatoryStateSatisfied: true },
            { id: 22, type: "STRING", fieldData: "", mandatoryStateSatisfied: false },
          ],
        }),
      ),
    );
  }

  /**
   * Serves a document whose Dose is stored as `stored` and becomes whatever
   * is autosaved, so a reload after a save returns what the server received.
   * Returns the values autosaved.
   */
  function serveDoseDocument(stored: string) {
    const autosaved: Array<string | null> = [];
    let doseData = stored;
    server.use(
      http.post("*/workspace/editor/structuredDocument/ajax/autosaveField", async ({ request }) => {
        const value = new URLSearchParams(await request.text()).get("dataValue");
        autosaved.push(value);
        doseData = value ?? doseData;
        return HttpResponse.json({ data: true });
      }),
      http.post("*/workspace/editor/structuredDocument/ajax/saveStructuredDocument", () =>
        HttpResponse.json({ data: "/workspace/editor/structuredDocument/552" }),
      ),
      http.get("*/workspace/editor/structuredDocument/ajax/getUpdatedFields", () =>
        HttpResponse.json({
          data: [
            { id: 21, type: "NUMBER", fieldData: doseData, mandatoryStateSatisfied: true },
            { id: 22, type: "STRING", fieldData: "", mandatoryStateSatisfied: false },
          ],
        }),
      ),
    );
    return autosaved;
  }

  afterEach(() => {
    vi.useRealTimers();
  });

  describe("whose typed value is not a number, so checkAndMarkNumber restores the last value", () => {
    test("shows its dependents again once focus has landed", async () => {
      await renderDosePage("7");
      vi.useFakeTimers();
      typeDose("abc");
      vi.advanceTimersByTime(TYPING_PAUSE_MS);
      expect(reasonRow()).not.toBeVisible();

      legacy.checkAndMarkNumber(dose());
      vi.advanceTimersByTime(0);

      expect(dose()).toHaveValue("7");
      expect(reasonRow()).toBeVisible();
    });

    test("restores the number an autosave restored, with its dependents", async () => {
      await renderDosePage("7");
      legacy._updateAutosavedFields([{ id: 21, fieldData: "3" }]);
      expect(reasonRow()).not.toBeVisible();
      vi.useFakeTimers();

      typeDose("abc");
      legacy.checkAndMarkNumber(dose());
      vi.advanceTimersByTime(0);

      expect(dose()).toHaveValue("3");
      expect(reasonRow()).not.toBeVisible();
    });

    test("restores the number the server reloaded, with its dependents", async () => {
      await renderDosePage("7");
      serveDose("3");
      await legacy.updateFieldsContentFromServer(true);
      expect(reasonRow()).not.toBeVisible();
      vi.useFakeTimers();

      typeDose("abc");
      legacy.checkAndMarkNumber(dose());
      vi.advanceTimersByTime(0);

      expect(dose()).toHaveValue("3");
      expect(reasonRow()).not.toBeVisible();
    });

    test("keeps a dependent the user tabbed into shown until focus leaves it", async () => {
      await renderDosePage("3");
      vi.useFakeTimers();
      typeDose("9");
      vi.advanceTimersByTime(TYPING_PAUSE_MS);
      expect(reasonRow()).toBeVisible();
      typeDose("9x");

      // a change event fires as Tab moves focus on
      legacy.checkAndMarkNumber(dose());
      reason().focus();
      vi.advanceTimersByTime(0);
      expect(reasonRow()).toBeVisible();
      expect(reason()).toHaveFocus();

      dose().focus();
      vi.advanceTimersByTime(0);
      expect(reasonRow()).not.toBeVisible();
      expect(region()).toHaveTextContent("One field is hidden: High dose reason.");
    });
  });

  test("cancelling edits applies and announces no update still waiting for typing to pause", async () => {
    let cancelled = false;
    server.use(
      http.post("*/workspace/editor/structuredDocument/ajax/cancelAutosavedEdits", () => {
        cancelled = true;
        return HttpResponse.json({ data: null });
      }),
    );
    await renderDosePage("7");
    vi.useFakeTimers();
    typeDose("3");

    legacy.cancelAutosavedEdits();
    await vi.waitUntil(() => cancelled);
    vi.advanceTimersByTime(TYPING_PAUSE_MS);

    expect(reasonRow()).toBeVisible();
    expect(region()).toBeEmptyDOMElement();
  });

  test("saving while the number still has focus, before its change event, submits it, and Sign reads the visibility it gives", async () => {
    await renderDosePage("7");
    const autosaved = serveDoseDocument("7");
    typeDose("3");

    // as a keyboard shortcut invokes it, so the input fires no change event
    legacy.saveStructuredDocument(false, false);

    await waitFor(() => expect(renderToolbar).toHaveBeenCalled());
    expect(renderToolbar).toHaveBeenLastCalledWith({ canSign: true });
    expect(autosaved).toEqual(["3"]);
    expect(dose()).toHaveValue("3");
    expect(reasonRow()).not.toBeVisible();
    expect(dose()).toHaveFocus();
  });

  test("saving in the same tick as an invalid number is reverted autosaves nothing for it, and Sign follows the reverted value", async () => {
    await renderDosePage("7");
    const autosaved = serveDoseDocument("7");
    vi.useFakeTimers();
    typeDose("abc");
    legacy.checkAndMarkNumber(dose());

    legacy.saveStructuredDocument(false, false);

    await vi.waitUntil(() => renderToolbar.mock.calls.length > 0);
    expect(renderToolbar).toHaveBeenLastCalledWith({ canSign: false });
    expect(autosaved).toEqual([]);
    expect(dose()).toHaveValue("7");
    expect(reasonRow()).toBeVisible();
  });
});
