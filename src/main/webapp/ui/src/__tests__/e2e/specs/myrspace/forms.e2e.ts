import { expect, type Page } from "@playwright/test";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import { uniqueName } from "@/__tests__/e2e/testData";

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

/**
 * Playwright does not report `navigator.sendBeacon` requests, so the page records the form ids it
 * asks to unlock, whether by beacon or by the keepalive `fetch` fallback.
 */
async function recordUnlocks(page: Page): Promise<() => Promise<Array<string | null>>> {
  await page.addInitScript(() => {
    const record = (url: string, body: unknown) => {
      if (!url.includes("/workspace/editor/form/unlockform")) {
        return;
      }
      const ids = JSON.parse(localStorage.getItem("e2eUnlocks") ?? "[]") as Array<string | null>;
      ids.push(new URLSearchParams(String(body)).get("id"));
      localStorage.setItem("e2eUnlocks", JSON.stringify(ids));
    };
    const sendBeacon = navigator.sendBeacon.bind(navigator);
    navigator.sendBeacon = (url, body) => {
      record(String(url), body);
      return sendBeacon(url, body);
    };
    const fetch = window.fetch.bind(window);
    window.fetch = (input, init) => {
      record(String(input), init?.body);
      return fetch(input, init);
    };
  });
  return () => page.evaluate(() => JSON.parse(localStorage.getItem("e2eUnlocks") ?? "[]") as Array<string | null>);
}

test.describe("My RSpace form edit lock", () => {
  test("As a form author, leaving the editor of a published form releases its edit lock", async ({
    page,
    clientForms,
    pageCreateForm,
  }) => {
    const form = await clientForms.create({
      name: uniqueName("LockedPublishedForm"),
      fields: [{ name: "Text", type: "String" }],
    });
    await clientForms.publish(form.id);
    const unlockedIds = await recordUnlocks(page);
    await pageCreateForm.openExisting(form.id);

    await page.goto("/workspace");

    // the editor works on a temporary copy, so the unlock must name the published form
    await expect.poll(unlockedIds).toEqual([String(form.id)]);
  });

  test("As a form author, saving a new form and leaving sends one unlock", async ({
    page,
    clientForms,
    pageCreateForm,
  }) => {
    const form = await clientForms.create({
      name: uniqueName("LockedNewForm"),
      fields: [{ name: "Text", type: "String" }],
    });
    const unlockedIds = await recordUnlocks(page);
    await pageCreateForm.openExisting(form.id);

    // the save releases nothing on the server, so leaving the editor is the one release
    await pageCreateForm.saveAndClose();

    await expect.poll(unlockedIds).toEqual([String(form.id)]);
  });
});
