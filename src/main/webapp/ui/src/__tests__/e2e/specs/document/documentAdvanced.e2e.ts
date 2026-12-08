import { expect } from "@playwright/test";
import { dynamicUserTest } from "@/__tests__/e2e/fixtures/dynamicUser";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { alphaNumericUnique, uniqueName } from "@/__tests__/e2e/testData";
import { readArchiveDocuments } from "@/__tests__/e2e/zipArchive";

test.describe("Document editor menus and history", () => {
  test("As a user, each of the seven TinyMCE menus exposes its expected actions", async ({ pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("", 0);
    const menus = {
      File: ["Save", "Print...", "Find and replace...", "Select all", "Undo", "Redo", "Create a snippet"],
      Insert: [
        "From Gallery",
        "External Link",
        "Internal Link",
        "Equation",
        "File from computer",
        "Special character...",
        "Nonbreaking space",
        "Date/time",
        "Horizontal line",
        "Comment",
        "Sketch",
      ],
      Format: [
        "Bold",
        "Italic",
        "Underline",
        "Clear formatting",
        "Strikethrough",
        "Superscript",
        "Subscript",
        "Formats",
        "Increase indent",
        "Decrease indent",
      ],
      Table: [
        "Insert Table",
        "Insert Advanced Table",
        "Insert Calculations Table",
        "Table properties",
        "Delete table",
        "Cell",
        "Row",
        "Column",
      ],
      View: ["Visual aids", "Show blocks", "Show invisible characters", "Source code", "Preview", "Fullscreen editing"],
      "Science Tools": ["Dilution calculator", "PCR Master Mix", "Other tools..."],
      "Online Tools": [
        "Buffer Calculator",
        "CalculatorSoup.com",
        "PubMed Advanced Search",
        "Sigma-Aldrich.com",
        "ScienceGateway.org",
      ],
    };
    for (const [name, expected] of Object.entries(menus)) {
      await field.openMenu(name);
      for (const item of expected) {
        await expect.soft(field.menuItem(item), `${name} > ${item}`).toBeVisible();
      }
      await field.closeMenu();
    }
  });

  test("As a user, the molarity calculator opens the intended external tool", async ({ pageWorkspace, context }) => {
    await context.route("https://www.sigmaaldrich.com/**", (route) =>
      route.fulfill({ status: 200, body: "Calculator boundary" }),
    );
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("", 0);
    const popup = await field.openMolarityCalculator();
    await expect(popup).toHaveURL(
      "https://www.sigmaaldrich.com/chemistry/stockroom-reagents/learning-center/technical-library/molarity-calculator.html",
    );
    await popup.close();
  });

  test("As a user, each saved equation revision retains its original LaTeX, and an HTML payload never renders or executes", async ({
    page,
    pageWorkspace,
    pageDocument,
    pageDocumentRevisions,
  }) => {
    const name = uniqueName("e2e-equation-history");
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    await editor.header.rename(name);
    const id = editor.getId();
    // A <script> inserted via innerHTML never runs, so it couldn't detect unsanitised rendering; onerror does.
    const htmlPayload = "<img src=x onerror=alert(1)>";
    const equations = [String.raw`x^2 + \sqrt{y}`, htmlPayload, String.raw`\pi r^2`];
    const dialogs: string[] = [];
    page.on("dialog", async (dialog) => {
      dialogs.push(dialog.message());
      await dialog.dismiss();
    });
    const versions: number[] = [];
    const initialField = await editor.getField("", 0);
    await initialField.insertEquation(equations[0]);
    await editor.saveAndView();
    await pageDocumentRevisions.openForDocument(id);
    versions.push(await pageDocumentRevisions.latestVersion());
    for (const equation of equations.slice(1)) {
      await pageWorkspace.open();
      await pageWorkspace.searchBar.search(name);
      await pageWorkspace.table.openRecord(name);
      const field = await pageDocument.editField("", 0);
      await field.editEquation(equation);
      await field.saveAndFinishEditing();
      await pageDocumentRevisions.openForDocument(id);
      versions.push(await pageDocumentRevisions.latestVersion());
    }
    expect(new Set(versions).size, "Each explicit save creates a distinct revision").toBe(equations.length);
    for (const [index, version] of versions.entries()) {
      await pageDocumentRevisions.openForDocument(id);
      await pageDocumentRevisions.openVersion(version);
      await expect(await pageDocument.equationInField("", 0)).toHaveAttribute("data-equation", equations[index]);
      await expect(page.locator('img[src="x"]'), "The payload must not render as an element").toHaveCount(0);
    }
    expect(dialogs, "The payload is stored as equation text and never executed").toEqual([]);
  });
});

test.describe("Document comments", () => {
  test("As a user, adding a comment keeps later editor requests asynchronous", async ({ page, pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    await (await editor.getField("", 0)).insertComment("first comment");
    const view = await editor.saveAndView();
    await page.route(
      "**/structuredDocument/addComment",
      (route) => route.fulfill({ json: { data: null, errorMsg: { errorMessages: ["rejected"] } } }),
      { times: 1 },
    );

    await (await view.getFieldViewContent("", 0)).locator(".commentIcon").click();
    const dialog = page.getByRole("dialog", { name: "Comments" });
    await dialog.getByRole("textbox").fill("second comment");
    await Promise.all([
      page.waitForResponse("**/structuredDocument/addComment"),
      dialog.getByRole("button", { name: "Save", exact: true }).click(),
    ]);

    await expect(dialog).toBeVisible();
    const async = await page.evaluate(
      () => (window as unknown as { $: { ajaxSettings: { async?: boolean } } }).$.ajaxSettings.async,
    );
    expect(async, "a rejected comment must not leave jQuery synchronous").toBe(true);
  });

  test("As a user, I can reply to an existing comment from the editor", async ({ pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("", 0);
    await field.insertComment("first comment");

    const { dialog, content } = await field.openExistingComment();
    await expect(content.getByRole("cell", { name: "first comment", exact: true })).toBeVisible();
    await content.getByRole("textbox", { name: /Enter a new comment/ }).fill("a reply");
    await dialog.getByRole("button", { name: "Add comment", exact: true }).click();
    await dialog.waitFor({ state: "hidden" });

    const reopened = await field.openExistingComment();
    await expect(reopened.content.getByRole("cell", { name: "a reply", exact: true })).toBeVisible();
    await expect(field.commentIcon).toHaveCount(1);
  });

  test("As a user, cancelling the comment dialog during a slow save inserts no comment marker", async ({
    page,
    pageWorkspace,
  }) => {
    const pageErrors: Array<Error> = [];
    page.on("pageerror", (error) => pageErrors.push(error));
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("", 0);
    let markSaveSent = () => {};
    const saveSent = new Promise<void>((resolve) => {
      markSaveSent = resolve;
    });
    let releaseSave = () => {};
    const saveReleased = new Promise<void>((resolve) => {
      releaseSave = resolve;
    });
    await page.route("**/structuredDocument/insertComment", async (route) => {
      markSaveSent();
      await saveReleased;
      // closing the dialog may already have aborted the request
      await route.fulfill({ json: { data: 1, errorMsg: null } }).catch(() => {});
    });
    const isInsert = (request: { url(): string }) => request.url().includes("/structuredDocument/insertComment");
    const settled = Promise.race([
      page.waitForEvent("requestfailed", isInsert),
      page.waitForEvent("requestfinished", isInsert),
    ]).catch(() => {});

    const dialog = await field.openNewComment("cancelled comment");
    await dialog.getByRole("button", { name: "Add comment", exact: true }).click();
    await saveSent;
    await dialog.getByRole("button", { name: "Cancel", exact: true }).click();
    await page.getByRole("button", { name: "Yes, cancel", exact: true }).click();
    await dialog.waitFor({ state: "hidden" });
    releaseSave();
    await settled;

    await expect(field.commentIcon).toHaveCount(0);
    expect(pageErrors).toEqual([]);
  });

  test("As a user, reopening the comments dialog inserts the comment once", async ({ page, pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("", 0);
    await field.waitForReady();
    for (let i = 0; i < 3; i++) {
      await field.openCommentDialog();
      await field.closeCommentDialog();
    }
    const insertRequests: string[] = [];
    page.on("request", (request) => {
      if (new URL(request.url()).pathname.endsWith("/workspace/editor/structuredDocument/insertComment")) {
        insertRequests.push(request.url());
      }
    });

    await field.insertComment(alphaNumericUnique("Comment"));

    await expect(field.commentIcon).toHaveCount(1);
    expect(insertRequests, "Only the open dialog's handler posts the comment").toHaveLength(1);
  });
});

test.describe("Document sketches", () => {
  test("As a user, a reopened sketch loads its drawing before I insert it again", async ({ page, pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("", 0);

    const dialog = await field.openSketch();
    const canvas = dialog.locator("iframe").contentFrame();
    // Zwibbler's tools are unlabelled images; the title is their only name
    await canvas.getByTitle("Rectangle tool").click();
    const box = await canvas.locator("#image-editorSketch canvas").first().boundingBox();
    if (!box) {
      throw new Error("The sketch canvas has no size");
    }
    await page.mouse.move(box.x + 100, box.y + 100);
    await page.mouse.down();
    await page.mouse.move(box.x + 200, box.y + 180, { steps: 5 });
    await page.mouse.up();
    const first = await field.insertSketch(dialog);
    expect(first.get("annotations")).toContain("PathNode");

    const [annotations] = await Promise.all([
      page.waitForResponse((res) => res.url().includes("/image/ajax/loadSketchImageAnnotations")),
      field.openSketch(),
    ]);
    expect(annotations.ok()).toBe(true);
    const second = await field.insertSketch(dialog);

    // without the loaded drawing the second save would store an empty sketch over the first
    expect(second.get("annotations")).toContain("PathNode");
    expect(second.get("sketchId")).toBe(await field.sketchImage.getAttribute("id"));
    await expect(field.sketchImage).toHaveCount(1);
  });
});

dynamicUserTest.describe("Choice fields", () => {
  dynamicUserTest(
    "As a user, a single-selection Choice field shows radio buttons, and a field holding several values keeps them all",
    async ({ clientForms, clientDocuments, pageWorkspace, pageDocument, componentDocumentFields }) => {
      dynamicUserTest.setTimeout(90_000);
      const options = ["a", "b", "c"];
      const form = await clientForms.create({
        name: uniqueName("ChoiceModesForm"),
        fields: [
          { name: "OneOption", type: "Choice", options, defaultOptions: ["a"], multipleChoice: false },
          { name: "ManyOptions", type: "Choice", options, defaultOptions: ["a"], multipleChoice: true },
          { name: "LegacyDefaults", type: "Choice", options, defaultOptions: ["a", "c"], multipleChoice: false },
          { name: "GrowsLater", type: "Choice", options, defaultOptions: ["a"], multipleChoice: false },
          { name: "ShrinksLater", type: "Choice", options, defaultOptions: ["a", "c"], multipleChoice: false },
          { name: "Cleared", type: "Choice", options, defaultOptions: ["a"], multipleChoice: false },
        ],
      });
      const document = await clientDocuments.create({ name: uniqueName("ChoiceModesDocument"), form: { id: form.id } });
      await pageWorkspace.openDocument(document.id);

      await expect(await componentDocumentFields.choiceOptions("OneOption", "radio")).toHaveCount(3);
      await expect(await componentDocumentFields.choiceOptions("OneOption", "checkbox")).toHaveCount(0);
      await expect(await componentDocumentFields.choiceOptions("ManyOptions", "checkbox")).toHaveCount(3);
      // A single field that already stores two values keeps checkboxes, so neither value is lost.
      await expect(await componentDocumentFields.choiceOptions("LegacyDefaults", "checkbox")).toHaveCount(3);
      await expect(await componentDocumentFields.choiceOptions("GrowsLater", "radio")).toHaveCount(3);
      await expect(await componentDocumentFields.choiceOptions("ShrinksLater", "checkbox")).toHaveCount(3);

      // Another client changes how many values these fields hold; the refresh on edit recomputes the
      // input type, so two values become checkboxes and a single field back at one value gets radios.
      const fieldId = (name: string) => {
        const field = document.fields.find((f) => f.name === name);
        if (!field) throw new Error(`The created document has no ${name} field.`);
        return field.id;
      };
      await clientDocuments.update(document.id, {
        fields: [
          { id: fieldId("GrowsLater"), content: "a,b" },
          { id: fieldId("ShrinksLater"), content: "b" },
        ],
      });

      await componentDocumentFields.setOptions("OneOption", ["b"]);
      await componentDocumentFields.setOptions("ManyOptions", ["a", "b"]);
      await componentDocumentFields.setOptions("LegacyDefaults", ["a", "b", "c"]);
      await componentDocumentFields.setOptions("GrowsLater", ["a", "b", "c"]);
      await componentDocumentFields.setOptions("ShrinksLater", ["c"]);
      await expect(await componentDocumentFields.choiceOptions("ShrinksLater", "radio")).toHaveCount(3);
      // Radios cannot be unticked, so a single field is cleared with its own button.
      await componentDocumentFields.clearChoice("Cleared");

      await pageDocument.leaveWithoutSaving();
      await pageWorkspace.openDocument(document.id);
      for (const [name, value, role] of [
        ["OneOption", "b", "radio"],
        ["ManyOptions", "a,b", "checkbox"],
        ["LegacyDefaults", "a,b,c", "checkbox"],
        ["GrowsLater", "a,b,c", "checkbox"],
        ["ShrinksLater", "c", "radio"],
        ["Cleared", "", "radio"],
      ] as const) {
        await expect(await componentDocumentFields.value(name)).toHaveText(value);
        await expect(await componentDocumentFields.choiceOptions(name, role)).toHaveCount(3);
      }
    },
  );

  dynamicUserTest(
    "As a user, a multiple-selection Choice field keeps checkboxes at one or no value and saves any number of ticks",
    async ({ clientForms, clientDocuments, pageWorkspace, pageDocument, componentDocumentFields }) => {
      dynamicUserTest.setTimeout(90_000);
      const options = ["a", "b", "c"];
      const multi = (name: string, defaultOptions: string[]) =>
        ({ name, type: "Choice", options, defaultOptions, multipleChoice: true }) as const;
      const form = await clientForms.create({
        name: uniqueName("MultiChoiceForm"),
        fields: [
          multi("OneValue", ["a"]),
          multi("NoValue", []),
          multi("RefreshedToOne", ["a", "b"]),
          multi("RefreshedToNone", ["a", "b"]),
          multi("SeveralOptions", []),
          multi("ClearedOptions", ["a", "b"]),
          multi("EveryOption", ["a"]),
        ],
      });
      const document = await clientDocuments.create({ name: uniqueName("MultiChoiceDocument"), form: { id: form.id } });
      await pageWorkspace.openDocument(document.id);

      const expectCheckboxes = async (name: string, checked: string[]) => {
        await expect(await componentDocumentFields.choiceOptions(name, "radio")).toHaveCount(0);
        await expect(await componentDocumentFields.choiceOptions(name, "checkbox")).toHaveCount(3);
        for (const option of options) {
          const input = await componentDocumentFields.choiceOptions(name, "checkbox", option);
          if (checked.includes(option)) await expect(input).toBeChecked();
          else await expect(input).not.toBeChecked();
        }
      };
      await expectCheckboxes("OneValue", ["a"]);
      await expectCheckboxes("NoValue", []);

      // The refresh on the first edit must not apply the single-field "one value means radios" rule.
      const fieldId = (name: string) => {
        const field = document.fields.find((f) => f.name === name);
        if (!field) throw new Error(`The created document has no ${name} field.`);
        return field.id;
      };
      await clientDocuments.update(document.id, {
        fields: [
          { id: fieldId("RefreshedToOne"), content: "c" },
          { id: fieldId("RefreshedToNone"), content: "" },
        ],
      });
      await componentDocumentFields.setOptions("SeveralOptions", ["a", "c"]);
      await expectCheckboxes("RefreshedToOne", ["c"]);
      await expectCheckboxes("RefreshedToNone", []);

      await componentDocumentFields.setOptions("ClearedOptions", []);
      await componentDocumentFields.setOptions("EveryOption", ["a", "b", "c"]);

      await pageDocument.leaveWithoutSaving();
      await pageWorkspace.openDocument(document.id);
      for (const [name, value] of Object.entries({
        OneValue: "a",
        NoValue: "",
        RefreshedToOne: "c",
        RefreshedToNone: "",
        SeveralOptions: "a,c",
        ClearedOptions: "",
        EveryOption: "a,b,c",
      })) {
        await expect(await componentDocumentFields.value(name)).toHaveText(value);
        await expectCheckboxes(name, value === "" ? [] : value.split(","));
      }
    },
  );

  dynamicUserTest(
    "As a user, a single-selection Choice field holding several values gets radio buttons once I leave it at one",
    async ({ clientForms, clientDocuments, pageWorkspace, pageDocument, componentDocumentFields }) => {
      dynamicUserTest.setTimeout(90_000);
      const quoted = 'say "hi"';
      const options = ["a", quoted, "c"];
      const form = await clientForms.create({
        name: uniqueName("LegacyChoiceForm"),
        fields: [
          { name: "Legacy", type: "Choice", options, defaultOptions: ["a", quoted], multipleChoice: false },
          { name: "Other", type: "Choice", options, defaultOptions: [], multipleChoice: false },
        ],
      });
      const document = await clientDocuments.create({
        name: uniqueName("LegacyChoiceDocument"),
        form: { id: form.id },
      });
      await pageWorkspace.openDocument(document.id);
      await expect(await componentDocumentFields.choiceOptions("Legacy", "checkbox")).toHaveCount(3);

      await componentDocumentFields.setOptions("Legacy", [quoted]);
      await expect(await componentDocumentFields.choiceOptions("Legacy", "radio")).toHaveCount(3);
      // Moving to another field and back keeps the edit lock, so no server refresh resets the input type.
      await componentDocumentFields.setOptions("Other", ["a"]);
      await componentDocumentFields.setOptions("Legacy", ["c"]);
      await expect(await componentDocumentFields.choiceOptions("Legacy", "checkbox")).toHaveCount(0);
      await expect(await componentDocumentFields.choiceOptions("Legacy", "radio", quoted)).not.toBeChecked();
      await componentDocumentFields.setOptions("Other", ["c"]);
      await componentDocumentFields.setOptions("Legacy", [quoted]);

      await pageDocument.leaveWithoutSaving();
      await pageWorkspace.openDocument(document.id);
      await expect(await componentDocumentFields.value("Legacy")).toHaveText(quoted);
      const quotedRadio = await componentDocumentFields.choiceOptions("Legacy", "radio", quoted);
      await expect(quotedRadio).toHaveValue(quoted);
      await expect(quotedRadio).toBeChecked();
    },
  );
});

dynamicUserTest.describe("Document recovery and downloadable exports", () => {
  for (const notebookEntry of [false, true]) {
    dynamicUserTest(
      `As a user, I recover autosaved custom fields after reopening a ${notebookEntry ? "notebook entry" : "document"}`,
      async ({
        clientForms,
        clientDocuments,
        clientFolders,
        pageWorkspace,
        pageDocument,
        pageNotebook,
        componentDocumentFields,
      }) => {
        dynamicUserTest.setTimeout(90_000);
        const form = await clientForms.create({
          name: uniqueName("AutosaveForm"),
          fields: [
            { name: "MyDate", type: "Date", defaultValue: Date.UTC(2020, 0, 1) },
            { name: "MyNumber", type: "Number", defaultValue: 5 },
            { name: "MyString", type: "String", defaultValue: "original" },
            { name: "MyTime", type: "Time", defaultValue: 9900000 },
            { name: "MyChoice", type: "Choice", options: ["a", "b", "c"], defaultOptions: ["a"], multipleChoice: true },
            { name: "MyRadio", type: "Radio", options: ["a", "b"], defaultOption: "a" },
            { name: "MyText", type: "Text", defaultValue: "<p>Original text</p>" },
          ],
        });
        const notebook = notebookEntry
          ? await clientFolders.create({ name: uniqueName("AutosaveNotebook"), notebook: true })
          : undefined;
        const document = await clientDocuments.create({
          name: uniqueName("AutosaveDocument"),
          form: { id: form.id },
          ...(notebook ? { parentFolderId: notebook.id } : {}),
        });
        const recoveredText = alphaNumericUnique("RecoveredText");
        await pageWorkspace.openDocument(document.id);
        await componentDocumentFields.setInput("MyDate", "2020-01-08");
        await componentDocumentFields.setInput("MyNumber", "10.0");
        await componentDocumentFields.setInput("MyString", "Recovered string");
        await componentDocumentFields.setInput("MyTime", "20:40");
        await componentDocumentFields.setOptions("MyChoice", ["b", "c"]);
        await componentDocumentFields.setOptions("MyRadio", ["b"]);
        const field = await pageDocument.editField("MyText");
        await field.fillAndWaitForAutosave(recoveredText);

        await pageDocument.leaveWithoutSaving();
        if (notebook) {
          await pageWorkspace.searchBar.search(notebook.name);
          await pageWorkspace.table.openNotebook(notebook.name);
          await pageNotebook.isLoaded();
          await expect.poll(() => pageNotebook.header.getName()).toBe(document.name);
        } else {
          await pageWorkspace.openDocument(document.id);
        }
        for (const [name, value] of Object.entries({
          MyDate: "2020-01-08",
          MyNumber: "10.0",
          MyString: "Recovered string",
          MyTime: "20:40",
          MyChoice: notebook ? "b, c" : "b,c",
          MyRadio: "b",
        })) {
          if (notebook) {
            await expect.poll(() => componentDocumentFields.notebookValue(name)).toBe(value);
          } else {
            await expect(await componentDocumentFields.value(name)).toHaveText(value);
          }
        }
        if (notebook) {
          await expect.poll(() => componentDocumentFields.notebookValue("MyText")).toContain(recoveredText);
        } else {
          await expect(await pageDocument.getFieldViewContent("MyText")).toContainText(recoveredText);
        }
      },
    );
  }

  for (const format of ["html", "xml"] as const) {
    dynamicUserTest(
      `As a user, I download a complete ${format.toUpperCase()} export from its notification`,
      async ({ pageWorkspace, componentExportWizard, componentNotifications }) => {
        const name = uniqueName(`e2e-${format}-notification`);
        const content = alphaNumericUnique("ExportedDocumentContent");
        await pageWorkspace.open();
        const editor = await pageWorkspace.createBasicDocument();
        await editor.header.rename(name);
        await (await editor.getField("", 0)).fill(content);
        const document = await editor.saveAndView();
        await document.toolbar.actions.exportButton.click();
        await componentExportWizard.waitForOpen();
        await componentExportWizard.selectFormat(format);
        await componentExportWizard.next();
        await componentExportWizard.fillExportDescription(name);
        await componentExportWizard.submit();
        const download = await componentNotifications.downloadExport(name);
        expect(await download.failure()).toBeNull();
        expect(download.suggestedFilename()).toContain(name);
        const path = await download.path();
        if (!path) {
          throw new Error("The completed export download has no local file.");
        }
        const exportedDocuments = await readArchiveDocuments(path, format);
        expect(
          exportedDocuments.some((entry) => entry.includes(name) && entry.includes(content)),
          "Export contains the selected document's name and saved field contents",
        ).toBe(true);
      },
    );
  }
});
