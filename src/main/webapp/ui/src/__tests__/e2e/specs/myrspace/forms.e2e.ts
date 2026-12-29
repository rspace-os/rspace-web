import { expect } from "@playwright/test";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import { uniqueName } from "@/__tests__/e2e/testData";

test.describe("My RSpace forms", () => {
  test("As a user, number fields validate names, ranges, and default values", async ({ pageMyRSpace }) => {
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    const field = await form.fields.addField("Number", "a".repeat(51));
    await expect(field.problem("Use at most 50 characters.")).toBeVisible();
    await form.saveAndCloseExpectingProblems();

    await field.setName("measurement");
    const measurement = form.field("measurement");
    await measurement.fillNumberValues({ min: "10", max: "0" });
    await expect(measurement.problem("The minimum cannot be more than the maximum.")).toBeVisible();

    await measurement.fillNumberValues({ defaultValue: "10", min: "15", max: "" });
    await expect(measurement.problem("The default cannot be less than the minimum.")).toBeVisible();

    await measurement.fillNumberValues({ defaultValue: "10", min: "", max: "5" });
    await expect(measurement.problem("The default cannot be more than the maximum.")).toBeVisible();
    await form.saveAndCloseExpectingProblems();

    await measurement.fillNumberValues({ defaultValue: "", min: "", max: "" });
    // saving waits for the list of forms, so this only passes if the save went through
    await form.saveAndClose();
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
    const time = await form.addField("Time", "sample time");

    await time.moveToTop();
    await expect(form.fieldAt(0).nameInput).toHaveValue("sample time");
    const forms = await form.saveAndClose();
    await expect(forms.formRow(formName)).toBeVisible();

    const reopened = await forms.edit(formName);
    await expect(reopened.fieldAt(0).nameInput).toHaveValue("sample time");
  });

  test("As a user, I can show a field only when another field has a given answer, before the first save", async ({
    pageMyRSpace,
  }) => {
    const formName = uniqueName("e2e-display-rules");
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.rename(formName);

    const gmo = await form.fields.addField("Radio", "Is this a GMO?");
    await gmo.addOption("Yes");
    await gmo.addOption("No");
    await form.addField("String", "GMO permit", true);
    await form.field("GMO permit").showOnlyWhen("Is this a GMO?", ["Yes"]);
    await expect(form.field("Is this a GMO?").root).toContainText("Other fields depend on this field: GMO permit");

    const forms = await form.saveAndClose();
    const reopened = await forms.edit(formName);
    await expect(reopened.field("GMO permit").conditionSource).toHaveText("Is this a GMO?");
    await expect(reopened.field("GMO permit").displayCondition.getByRole("button", { name: "Yes" })).toBeVisible();
  });

  test("As a user, publishing blocks the page while the fields save, and a second click does nothing", async ({
    page,
    pageMyRSpace,
  }) => {
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.addField("String", "slow field");
    let fieldSaves = 0;
    await page.route("**/workspace/editor/form/ajax/fields?**", async (route) => {
      if (route.request().method() !== "POST") return route.fallback();
      fieldSaves++;
      await new Promise((resolve) => setTimeout(resolve, 1500));
      return route.fallback();
    });

    await page.getByRole("button", { name: "Publish" }).click();
    await expect(form.pageBlocker).toBeVisible();
    await page.getByRole("button", { name: "Publish" }).click({ force: true });

    await expect(page.getByRole("dialog").filter({ has: page.locator("#publishShareDlg") })).toBeVisible();
    expect(fieldSaves).toBe(1);
  });

  test("As a user, I cannot edit fields while publishing, and can again if I cancel", async ({
    page,
    pageMyRSpace,
  }) => {
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.addField("String", "held field");
    const nameInputs = form.fields.root.getByRole("textbox", { name: "Name", exact: true });
    const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
    let releaseDialog: () => void = () => {};
    let holdDialog = true;
    let dialogHeld = false;
    await page.route("**/workspace/editor/form/ajax/publishAndShare?**", async (route) => {
      if (route.request().method() === "GET") {
        if (holdDialog) {
          await new Promise<void>((resolve) => {
            releaseDialog = resolve;
            dialogHeld = true;
          });
        }
      } else {
        await delay(1500);
      }
      return route.fallback();
    });
    const shareDialog = page.getByRole("dialog").filter({ has: page.locator("#publishShareDlg") });

    // while the access dialog loads
    await page.getByRole("button", { name: "Publish" }).click();
    await expect(nameInputs).toHaveCount(0);
    await expect.poll(() => dialogHeld).toBe(true);
    releaseDialog();
    await expect(shareDialog).toBeVisible();
    await expect(nameInputs).toHaveCount(0);
    await shareDialog.getByRole("button", { name: "Cancel" }).click();
    await expect(nameInputs).toHaveCount(1);

    // while the publish request runs, and after it
    holdDialog = false;
    await page.getByRole("button", { name: "Publish" }).click();
    await shareDialog.getByRole("button", { name: "OK" }).click();
    await expect(nameInputs).toHaveCount(0);
    await expect(page.getByText(/This form is published\./)).toBeVisible();
    await expect(nameInputs).toHaveCount(0);
  });

  test("As a user, I can edit fields again and retry when publishing fails", async ({ page, pageMyRSpace }) => {
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.addField("String", "retried field");
    const nameInputs = form.fields.root.getByRole("textbox", { name: "Name", exact: true });
    const failNext = { GET: true, POST: true };
    await page.route("**/workspace/editor/form/ajax/publishAndShare?**", (route) => {
      const method = route.request().method() as keyof typeof failNext;
      if (failNext[method]) {
        failNext[method] = false;
        return route.fulfill({ status: 500, body: "failed" });
      }
      return route.fallback();
    });
    const alerts: Array<string> = [];
    page.on("dialog", (dialog) => {
      alerts.push(dialog.type());
      void dialog.accept();
    });
    const shareDialog = page.getByRole("dialog").filter({ has: page.locator("#publishShareDlg") });

    // the access dialog fails to load
    await page.getByRole("button", { name: "Publish" }).click();
    await expect.poll(() => alerts).toEqual(["alert"]);
    await expect(nameInputs).toHaveCount(1);
    await expect(shareDialog).toBeHidden();

    // the publish request fails
    await page.getByRole("button", { name: "Publish" }).click();
    await shareDialog.getByRole("button", { name: "OK" }).click();
    await expect.poll(() => alerts).toEqual(["alert", "alert"]);
    await expect(nameInputs).toHaveCount(1);
    await expect(page.getByRole("button", { name: "Publish" })).toBeVisible();

    await page.getByRole("button", { name: "Publish" }).click();
    await shareDialog.getByRole("button", { name: "OK" }).click();
    await expect(page.getByText(/This form is published\./)).toBeVisible();
  });

  test("As a user, a failed Save and Close still warns before I leave", async ({ page, pageMyRSpace }) => {
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.addField("String", "kept field");
    await page.route("**/workspace/editor/form/ajax/saveForm", (route) =>
      route.fulfill({ status: 500, body: "server error" }),
    );

    const fieldsSaved = page.waitForResponse(
      (response) => response.url().includes("/ajax/fields") && response.request().method() === "POST",
    );
    await page.getByRole("button", { name: "Save and Close" }).click();
    expect((await fieldsSaved).status()).toBe(200);
    await page.waitForResponse((response) => response.url().includes("/ajax/saveForm"));

    const leaving = page.waitForEvent("dialog");
    await page.close({ runBeforeUnload: true });
    const dialog = await leaving;
    expect(dialog.type()).toBe("beforeunload");
    await dialog.dismiss();
  });

  test("As a user, Revert asks before discarding the draft even when the fields fail to load", async ({
    page,
    pageMyRSpace,
  }) => {
    const formName = uniqueName("e2e-revert");
    await pageMyRSpace.open();
    const form = await pageMyRSpace.openCreateForm();
    await form.rename(formName);
    await form.addField("String", "a field");
    await form.publishWithoutSharing();
    const forms = await form.saveAndClose();

    await page.route("**/workspace/editor/form/ajax/fields?**", (route) => route.fulfill({ status: 500 }));
    let discards = 0;
    page.on("request", (request) => {
      if (request.url().includes("/ajax/abandonUpdateForm")) discards++;
    });
    await forms.formRow(formName).getByRole("link", { name: formName, exact: true }).click();
    await expect(page.getByText("The fields of this form could not be loaded.")).toBeVisible();

    await page.getByRole("button", { name: "Revert" }).click();
    const confirm = page.getByRole("dialog", { name: "Abandon the changes to this form?" });
    await confirm.getByRole("button", { name: "Cancel" }).click();

    await expect(confirm).toBeHidden();
    expect(discards).toBe(0);
    await expect(page).toHaveURL(/\/workspace\/editor\/form\/edit\//);
  });

  // Known bug: PRT-1148, the Manage Forms access dialog. Unskip once fixed.
  test.skip("As a user, I can publish a form, add it to the create menu, find it, and duplicate it", async ({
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
    const single = pageCreateForm.field("SingleChoice");
    await expect(single.choiceDefaults("radio")).toHaveCount(3);
    await expect(pageCreateForm.field("MultiChoice").choiceDefaults("checkbox")).toHaveCount(3);

    await expect(single.choiceDefault("radio", "a")).toBeChecked();
    await single.setMultipleChoice(true);
    await single.choiceDefault("checkbox", "b").check();
    // Switching back to single with two defaults keeps both ticked until the author picks one.
    await single.setMultipleChoice(false);
    await expect(single.choiceDefault("checkbox", "a")).toBeChecked();
    await expect(single.choiceDefault("checkbox", "b")).toBeChecked();
    await expect(single.clearChoiceDefault).toBeHidden();
    await pageCreateForm.saveAndCloseExpectingProblems();
    await expect(single.problem("A single-selection field can have only one default option.")).toBeVisible();

    await single.choiceDefault("checkbox", "c").check();
    await single.choiceDefault("checkbox", "a").uncheck();
    await expect(single.choiceDefault("checkbox", "b")).toBeChecked();
    await expect(single.choiceDefault("checkbox", "c")).toBeChecked();
    // Removing one of the two ticked defaults leaves one, so the selectors become radios.
    await single.removeOption("c");
    await expect(single.choiceDefault("radio", "a")).not.toBeChecked();
    await expect(single.choiceDefault("radio", "b")).toBeChecked();
    // A new option takes the current input type, and radios can be cleared back to no default.
    await single.addOption("d");
    await expect(single.choiceDefault("radio", "d")).not.toBeChecked();
    await single.clearChoiceDefault.click();
    await expect(single.choiceDefault("radio", "b")).not.toBeChecked();
    await pageCreateForm.saveAndClose();

    await pageCreateForm.openExisting(form.id);
    const reopened = pageCreateForm.field("SingleChoice");
    await expect(reopened.choiceDefaults("radio")).toHaveCount(3);
    for (const option of ["a", "b", "d"]) await expect(reopened.choiceDefault("radio", option)).not.toBeChecked();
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
    const expectDefaults = async (name: string, checked: ReadonlyArray<string>) => {
      const field = pageCreateForm.field(name);
      await expect(field.choiceDefaults("radio")).toHaveCount(0);
      await expect(field.choiceDefaults("checkbox")).toHaveCount(3);
      for (const option of options) {
        const input = field.choiceDefault("checkbox", option);
        if (checked.includes(option)) await expect(input).toBeChecked();
        else await expect(input).not.toBeChecked();
      }
    };
    await expectDefaults("NoDefault", []);
    await expectDefaults("OneDefault", ["a"]);

    const noDefault = pageCreateForm.field("NoDefault");
    await noDefault.choiceDefault("checkbox", "a").check();
    await noDefault.choiceDefault("checkbox", "c").check();

    // A single field with one default shows radios; switching to multiple keeps that default as a ticked checkbox.
    const becomesMulti = pageCreateForm.field("BecomesMulti");
    await expect(becomesMulti.choiceDefault("radio", "a")).toBeChecked();
    await becomesMulti.setMultipleChoice(true);
    await expect(becomesMulti.choiceDefault("checkbox", "a")).toBeChecked();
    await expect(becomesMulti.choiceDefaults("radio")).toHaveCount(0);
    await expect(becomesMulti.clearChoiceDefault).toBeHidden();
    await pageCreateForm.saveAndClose();

    await pageCreateForm.openExisting(form.id);
    await expectDefaults("NoDefault", ["a", "c"]);
    await expectDefaults("OneDefault", ["a"]);
    await expectDefaults("BecomesMulti", ["a"]);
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
    const legacy = pageCreateForm.field("Legacy");
    const expectLegacyDefaults = async () => {
      await expect(legacy.choiceDefault("checkbox", "a")).toBeChecked();
      await expect(legacy.choiceDefault("checkbox", quoted)).toBeChecked();
      await expect(legacy.choiceDefault("checkbox", "c")).not.toBeChecked();
    };
    await expectLegacyDefaults();

    // A third default is a new conflict, so it still blocks saving.
    await legacy.choiceDefault("checkbox", "c").check();
    await pageCreateForm.saveAndCloseExpectingProblems();
    await expect(legacy.problem("A single-selection field can have only one default option.")).toBeVisible();
    await legacy.choiceDefault("checkbox", "c").uncheck();
    await legacy.setMandatory(true);
    await pageCreateForm.saveAndClose();

    // Reopening reads the quoted option from the server, and saving again must not truncate it.
    await pageCreateForm.openExisting(form.id);
    await expectLegacyDefaults();
    await pageCreateForm.saveAndClose();
    await pageCreateForm.openExisting(form.id);
    await expectLegacyDefaults();
  });
});
