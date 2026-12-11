import { expect } from "@playwright/test";
import { FieldEditorDialogComponent } from "@/__tests__/e2e/components/myrspace/FieldEditorDialogComponent";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import { uniqueName } from "@/__tests__/e2e/testData";

test.describe("My RSpace form editor", () => {
  test("As a user, I can save a table in a Text field default and edit it", async ({ pageMyRSpace }) => {
    const formName = uniqueName("e2e-text-table");
    const cellText = "Cells & <tags> </textarea>";
    const editedCellText = `${cellText} edited`;
    await pageMyRSpace.open();
    let form = await pageMyRSpace.openCreateForm();
    await form.rename(formName);

    const editor = await form.openFieldEditor("Text");
    await editor.selectType("Number");
    await expect.poll(() => editor.hasTextDefaultEditorInstance()).toBe(false);
    await editor.selectType("Text");
    await editor.setName("table default");
    await editor.insertTextDefaultTable(cellText);
    await editor.save();
    await expect(form.textFieldPreview("table default").getByRole("cell", { name: cellText })).toBeVisible();

    const edit = await form.openFieldForEditing("table default");
    await edit.appendToTextDefaultCell(cellText, " edited");
    await edit.save();
    await expect(form.textFieldPreview("table default").getByRole("cell", { name: editedCellText })).toBeVisible();

    const cancelled = await form.openFieldForEditing("table default");
    await expect(cancelled.textDefaultCell(editedCellText)).toBeVisible();
    await cancelled.cancel();
    await expect.poll(() => cancelled.hasTextDefaultEditorInstance()).toBe(false);

    const forms = await form.saveAndClose();
    form = await forms.edit(formName);
    await expect(form.textFieldPreview("table default").getByRole("cell", { name: editedCellText })).toBeVisible();
  });

  test("As a user, a Text field form that loads after I cancel does not break the next Text field editor", async ({
    page,
    pageMyRSpace,
  }) => {
    const formName = uniqueName("e2e-cancel-load");
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.rename(formName);
    await form.addField("Text", "existing text");

    // The form for a new field of the chosen type; getFieldById loads an existing field.
    const fieldFormUrl = (url: URL) => url.pathname.endsWith("/workspace/editor/form/ajax/getField");
    let releaseFieldForm = () => {};
    const fieldFormHeld = new Promise<void>((resolve) => {
      releaseFieldForm = resolve;
    });
    await page.route(fieldFormUrl, async (route) => {
      await fieldFormHeld;
      await route.continue();
    });
    await page.getByRole("button", { name: "Add Field" }).click();
    const cancelled = new FieldEditorDialogComponent(page);
    await cancelled.waitUntilVisible();
    await cancelled.chooseType("Text");
    await cancelled.cancel();

    // Release the cancelled load only once the next Text editor is ready, so its response lands in that editor.
    const edit = await form.openFieldForEditing("existing text");
    await expect(edit.textDefaultBody).toHaveText("def");
    const lateResponse = page.waitForResponse((response) => fieldFormUrl(new URL(response.url())));
    releaseFieldForm();
    await lateResponse;
    await page.unroute(fieldFormUrl);
    // jQuery decrements $.active only after the response's success callbacks have run.
    await expect.poll(() => page.evaluate(() => (window as unknown as { $: { active: number } }).$.active)).toBe(0);

    await expect(edit.fieldForms).toHaveCount(1);
    await expect(edit.textDefaultBody).toHaveText("def");
    await expect(edit.insertTableButton).toBeVisible();
  });

  test("As a user, Save and Close works on a newly created form", async ({ page, pageMyRSpace }) => {
    const formName = uniqueName("e2e-save-close");
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await expect(page.locator("#blockUIContentTemplate")).toHaveCount(1);
    await form.rename(formName);
    await form.addField("String", "plain value");

    const forms = await form.saveAndClose();
    await expect(page.locator("#blockUIContentTemplate")).toHaveCount(1);
    await expect(forms.formRow(formName)).toBeVisible();
  });
});

// Known bug:  PRT-1148. Unskip once fixed.
test.describe
  .skip("My RSpace forms", () => {
    test("As a user, number fields validate names, ranges, and default values", async ({ pageMyRSpace }) => {
      await pageMyRSpace.open();
      const form = await pageMyRSpace.openCreateForm();
      const editor = await form.openFieldEditor("Number");

      await editor.setName("a".repeat(51));
      await editor.saveExpectingValidationError();
      await expect(editor.root).toBeVisible();

      await editor.setName("measurement");
      await editor.fillNumberValues({ min: "10", max: "0" });
      await editor.saveExpectingValidationError();
      await expect(editor.root).toBeVisible();

      await editor.fillNumberValues({ defaultValue: "10", min: "15", max: "" });
      await editor.saveExpectingValidationError();
      await expect(editor.root).toBeVisible();

      await editor.fillNumberValues({ defaultValue: "10", min: "", max: "5" });
      await editor.saveExpectingValidationError();
      await expect(editor.root).toBeVisible();

      await editor.fillNumberValues({ defaultValue: "", min: "", max: "" });
      await editor.save();
      await expect(form.fieldRow("measurement")).toBeVisible();
    });

    test("As a user, I can create a form that supports every field type and reorder its fields", async ({
      pageMyRSpace,
    }) => {
      const formName = uniqueName("e2e-all-fields");
      await pageMyRSpace.open();
      const form = await pageMyRSpace.openCreateForm();
      await form.rename(formName);

      await form.addField("String", "short text");
      await form.addField("Text", "long text");
      await form.addField("Number", "amount");
      await form.addField("Radio", "radio choice");
      await form.addField("Choice", "multiple choice");
      await form.addField("Date", "sample date");
      await form.addField("Time", "sample time");

      const reorder = await form.reorderFields();
      await reorder.select("sample time", "Time");
      await reorder.move("Top");
      await reorder.done();

      await expect(form.fieldRowAt(0)).toContainText("sample time");
      const forms = await form.saveAndClose();
      await expect(forms.formRow(formName)).toBeVisible();
    });

    test("As a user, I can publish a form, add it to the create menu, find it, and duplicate it", async ({
      pageMyRSpace,
    }) => {
      const formName = uniqueName("e2e-form-operations");
      await pageMyRSpace.open();
      const form = await pageMyRSpace.openCreateForm();
      await form.rename(formName);
      await form.addField("String", "required value", true);
      let forms = await form.saveAndClose();

      await forms.search(formName);
      await expect(forms.formRow(formName)).toBeVisible();
      await forms.configureAccess(formName, "READ", "NONE");
      await expect(forms.status(formName)).toContainText("PUBLISHED");

      await forms.toggleMenu(formName, "Add to Menu");
      await forms.duplicate(formName);
      await forms.search(formName);
      await expect(forms.formRow(formName)).toHaveCount(2);

      await pageMyRSpace.open();
      forms = await pageMyRSpace.openManageForms();
      await forms.search(formName);
      await expect(forms.formRow(formName)).toHaveCount(2);
    });
  });

test.describe("My RSpace Choice fields", () => {
  test("As a form author, a single-selection Choice field offers radio buttons and keeps exactly one default", async ({
    clientForms,
    pageCreateForm,
  }) => {
    const options = ["a", "b", "c"];
    const form = await clientForms.create({
      name: uniqueName("ChoiceEditorForm"),
      fields: [
        { name: "SingleChoice", type: "Choice", options, defaultOptions: ["a"], multipleChoice: false },
        { name: "MultiChoice", type: "Choice", options, defaultOptions: ["a"], multipleChoice: true },
      ],
    });
    await pageCreateForm.openExisting(form.id);
    await expect(pageCreateForm.fieldPreview("SingleChoice").getByRole("radio")).toHaveCount(3);
    await expect(pageCreateForm.fieldPreview("MultiChoice").getByRole("checkbox")).toHaveCount(3);

    const editor = await pageCreateForm.openFieldForEditing("SingleChoice");
    await expect(editor.choiceDefaultOption("radio", "a")).toBeChecked();
    await editor.setMultipleChoice(true);
    await editor.choiceDefaultOption("checkbox", "b").check();
    // Switching back to single with two defaults keeps both ticked until the author picks one.
    await editor.setMultipleChoice(false);
    await expect(editor.choiceDefaultOption("checkbox", "a")).toBeChecked();
    await expect(editor.choiceDefaultOption("checkbox", "b")).toBeChecked();
    await expect(editor.clearChoiceDefaultButton()).toBeHidden();
    await editor.saveExpectingValidationError();
    await expect(editor.root).toContainText("A single-selection field can have only one default option.");

    await editor.choiceDefaultOption("checkbox", "c").check();
    await editor.choiceDefaultOption("checkbox", "a").uncheck();
    await expect(editor.choiceDefaultOption("checkbox", "b")).toBeChecked();
    await expect(editor.choiceDefaultOption("checkbox", "c")).toBeChecked();
    // Deleting one of the two ticked defaults leaves one, so the selectors become radios.
    await editor.deleteChoiceOption("c");
    await expect(editor.choiceDefaultOption("radio", "a")).not.toBeChecked();
    await expect(editor.choiceDefaultOption("radio", "b")).toBeChecked();
    await editor.save();
    const singlePreview = pageCreateForm.fieldPreview("SingleChoice");
    await expect(singlePreview.getByRole("radio")).toHaveCount(2);
    await expect(singlePreview.getByRole("radio", { name: "b", exact: true })).toBeChecked();

    // An option added through "Add New" takes the current input type, and radios can be cleared back to no default.
    const reopened = await pageCreateForm.openFieldForEditing("SingleChoice");
    await reopened.addOption("d");
    await expect(reopened.choiceDefaultOption("radio", "d")).not.toBeChecked();
    await reopened.clearChoiceDefaultButton().click();
    await expect(reopened.choiceDefaultOption("radio", "b")).not.toBeChecked();
    await reopened.save();
    await expect(singlePreview.getByRole("radio")).toHaveCount(3);
    await expect(singlePreview.getByRole("radio", { checked: true })).toHaveCount(0);
  });

  test("As a form author, a multiple-selection Choice field offers checkboxes for any number of defaults", async ({
    clientForms,
    pageCreateForm,
  }) => {
    const options = ["a", "b", "c"];
    const form = await clientForms.create({
      name: uniqueName("MultiChoiceEditorForm"),
      fields: [
        { name: "NoDefault", type: "Choice", options, multipleChoice: true },
        { name: "OneDefault", type: "Choice", options, defaultOptions: ["a"], multipleChoice: true },
        { name: "BecomesMulti", type: "Choice", options, defaultOptions: ["a"], multipleChoice: false },
      ],
    });
    await pageCreateForm.openExisting(form.id);
    const expectPreview = async (name: string, checked: string[]) => {
      const preview = pageCreateForm.fieldPreview(name);
      await expect(preview.getByRole("radio")).toHaveCount(0);
      await expect(preview.getByRole("checkbox")).toHaveCount(3);
      for (const option of options) {
        const input = preview.getByRole("checkbox", { name: option, exact: true });
        if (checked.includes(option)) await expect(input).toBeChecked();
        else await expect(input).not.toBeChecked();
      }
    };
    await expectPreview("NoDefault", []);
    await expectPreview("OneDefault", ["a"]);

    let editor = await pageCreateForm.openFieldForEditing("OneDefault");
    await expect(editor.choiceDefaultOption("checkbox", "a")).toBeChecked();
    await expect(editor.choiceDefaultOption("radio", "a")).toHaveCount(0);
    await editor.cancel();

    editor = await pageCreateForm.openFieldForEditing("NoDefault");
    for (const option of options) {
      await expect(editor.choiceDefaultOption("checkbox", option)).not.toBeChecked();
    }
    await editor.choiceDefaultOption("checkbox", "a").check();
    await editor.choiceDefaultOption("checkbox", "c").check();
    await editor.save();
    await expectPreview("NoDefault", ["a", "c"]);

    // A single field with one default shows radios; switching to multiple keeps that default as a ticked checkbox.
    editor = await pageCreateForm.openFieldForEditing("BecomesMulti");
    await expect(editor.choiceDefaultOption("radio", "a")).toBeChecked();
    await editor.setMultipleChoice(true);
    await expect(editor.choiceDefaultOption("checkbox", "a")).toBeChecked();
    await expect(editor.choiceDefaultOption("radio", "b")).toHaveCount(0);
    await expect(editor.clearChoiceDefaultButton()).toBeHidden();
    await editor.save();
    await expectPreview("BecomesMulti", ["a"]);
  });

  test("As a form author, an unrelated edit keeps a single-selection field's existing defaults and option text", async ({
    clientForms,
    pageCreateForm,
  }) => {
    const quoted = 'say "hi"';
    const form = await clientForms.create({
      name: uniqueName("LegacyChoiceEditorForm"),
      fields: [
        {
          name: "Legacy",
          type: "Choice",
          options: ["a", quoted, "c"],
          defaultOptions: ["a", quoted],
          multipleChoice: false,
        },
      ],
    });
    await pageCreateForm.openExisting(form.id);
    const expectLegacyDefaults = async () => {
      const preview = pageCreateForm.fieldPreview("Legacy");
      await expect(preview.getByRole("checkbox", { name: "a", exact: true })).toBeChecked();
      await expect(preview.getByRole("checkbox", { name: quoted, exact: true })).toBeChecked();
      await expect(preview.getByRole("checkbox", { name: quoted, exact: true })).toHaveValue(quoted);
      await expect(preview.getByRole("checkbox", { name: "c", exact: true })).not.toBeChecked();
    };
    await expectLegacyDefaults();

    let editor = await pageCreateForm.openFieldForEditing("Legacy");
    await expect(editor.choiceDefaultOption("checkbox", quoted)).toHaveValue(quoted);
    // A third default is a new conflict, so it still blocks saving.
    await editor.choiceDefaultOption("checkbox", "c").check();
    await editor.saveExpectingValidationError();
    await expect(editor.root).toContainText("A single-selection field can have only one default option.");
    await editor.choiceDefaultOption("checkbox", "c").uncheck();
    await editor.setRequired(true);
    await editor.save();
    await expectLegacyDefaults();

    // Reopening renders the quoted option from the server, and saving again must not truncate it.
    editor = await pageCreateForm.openFieldForEditing("Legacy");
    await expect(editor.choiceDefaultOption("checkbox", quoted)).toBeChecked();
    await editor.save();
    await expectLegacyDefaults();
  });
});
