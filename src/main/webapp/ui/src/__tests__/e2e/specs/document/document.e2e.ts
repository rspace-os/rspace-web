import { expect, type Page, type Route } from "@playwright/test";
import { createDynamicUser } from "@/__tests__/e2e/createDynamicUser";
import { dynamicUserTest } from "@/__tests__/e2e/fixtures/dynamicUser";
import { test } from "@/__tests__/e2e/fixtures/flows";
import type { WorkspacePage } from "@/__tests__/e2e/pageObjects/workspace/WorkspacePage";
import { alphaNumericUnique, uniqueName } from "@/__tests__/e2e/testData";

const MULTI_FIELD_FORM = "Experiment";

/** Holds every field autosave sent between arm() and disarm() until the test takes its request and answers it. */
function holdAutosaves(page: Page) {
  let armed = false;
  const held: Array<{ route: Route; fieldId: string; dataValue: string }> = [];
  const waiting: Array<() => void> = [];
  return {
    install: () =>
      page.route("**/ajax/autosaveField", async (route) => {
        if (!armed) {
          await route.continue();
          return;
        }
        const sent = new URLSearchParams(route.request().postData() ?? "");
        held.push({ route, fieldId: sent.get("fieldId") ?? "", dataValue: sent.get("dataValue") ?? "" });
        for (const notify of waiting.splice(0)) notify();
      }),
    arm: () => {
      armed = true;
    },
    disarm: () => {
      armed = false;
    },
    /** The held request of this field ("" for any field), optionally the one whose sent value contains the given text. */
    async take(fieldId: string, valueContaining = "") {
      const matches = (r: (typeof held)[number]) =>
        (fieldId === "" || r.fieldId === fieldId) && r.dataValue.includes(valueContaining);
      while (!held.some(matches)) {
        await new Promise<void>((resolve) => waiting.push(resolve));
      }
      const { route } = held.splice(held.findIndex(matches), 1)[0];
      return {
        /** Answers the request and waits until the page has received the answer. */
        async answer(response: Parameters<Route["fulfill"]>[0]): Promise<void> {
          const received = page.waitForResponse((r) => r.request() === route.request());
          await route.fulfill(response);
          await received;
        },
      };
    },
  };
}

const AUTOSAVE_REFUSED = {
  status: 409,
  json: { data: null, errorMsg: { errorMessages: ["Already edited by another user"] } },
};

/** Deletes the named record and verifies it's gone from the listing and no longer searchable by content. */
async function deleteAndVerifyGone(
  pageWorkspace: WorkspacePage,
  docName: string,
  content: string,
  deleteDocument: { description: string; run: () => Promise<void> },
): Promise<void> {
  await test.step("Given searching its content finds exactly this document", async () => {
    await pageWorkspace.open();
    await expect(async () => {
      await pageWorkspace.searchBar.search(content);
      expect(await pageWorkspace.table.rowCount()).toBe(1);
      await expect(pageWorkspace.table.row(docName)).toBeVisible({ timeout: 1_000 });
    }).toPass({ timeout: 30_000 });
  });

  await test.step(`When I delete it ${deleteDocument.description}`, deleteDocument.run);

  await test.step("Then it's no longer found by name", async () => {
    await pageWorkspace.searchFor(docName);
    await expect(pageWorkspace.table.row(docName)).toHaveCount(0);
  });

  await test.step("And it's no longer searchable by its content", async () => {
    await pageWorkspace.searchBar.search(content);
    await expect(pageWorkspace.table.dataRows).toHaveCount(0);
  });
}

test.describe("Document CRUD and editing", () => {
  test("As a user, I can rename a document", async ({ page, pageWorkspace }) => {
    const original = uniqueName("e2e-doc-original");
    const renamed = uniqueName("e2e-doc-renamed");

    const doc = await test.step("Given I create a document from the 'Experiment' form", async () => {
      await pageWorkspace.open();
      return pageWorkspace.createDocumentFromForm(MULTI_FIELD_FORM);
    });

    await test.step(`And name it "${original}"`, async () => {
      await doc.rename(original);
    });

    await test.step("When I rename it", async () => {
      await doc.rename(renamed);
    });

    await test.step("Then the new name appears in the header and the browser tab title", async () => {
      expect(await doc.header.getName()).toBe(renamed);
      await expect(page).toHaveTitle(`${renamed} | ResearchSpace`);
    });
  });

  test("As a user, I can delete a basic document and it's no longer searchable by its content", async ({
    pageWorkspace,
  }) => {
    const docName = uniqueName("e2e-doc-delete-basic");
    const content = alphaNumericUnique("e2edocdeletebasiccontent");

    await test.step("Given a basic document with content exists", async () => {
      await pageWorkspace.open();
      const doc = await pageWorkspace.createBasicDocument();
      await doc.header.rename(docName);
      const field = await doc.getField("", 0);
      await field.fill(content);
      await doc.editToolbar.saveAndClose();
    });

    await deleteAndVerifyGone(pageWorkspace, docName, content, {
      description: "from the workspace selection bar",
      run: async () => {
        await pageWorkspace.open();
        await pageWorkspace.table.selectRecord(docName);
        await pageWorkspace.selectionBar.delete();
      },
    });
  });

  test("As a user, I can delete an experiment document and it's no longer searchable by its content", async ({
    pageWorkspace,
  }) => {
    const docName = uniqueName("e2e-doc-delete-experiment");
    const content = alphaNumericUnique("e2edocdeleteexperimentcontent");

    const docId = await test.step("Given an Experiment-form document with content exists", async () => {
      await pageWorkspace.open();
      const doc = await pageWorkspace.createDocumentFromForm(MULTI_FIELD_FORM);
      await doc.rename(docName);

      const field = await doc.editField("Method", 0);
      await field.fill(content);
      await field.saveAndFinishEditing();
      return doc.getId();
    });

    await deleteAndVerifyGone(pageWorkspace, docName, content, {
      description: "from the document view's Delete button",
      run: async () => {
        const doc = await pageWorkspace.openDocument(docId);
        await doc.delete();
      },
    });
  });

  test("As a user, Save & Clone, Save & New, and Save & View each save my edit before leaving it", async ({
    pageWorkspace,
    pageDocument,
    pageDocumentEditor,
    clientDocuments,
  }) => {
    const docName = uniqueName("e2e-doc-save-variants");
    const content1 = uniqueName("e2e-doc-save-variants-content1");
    const content2 = uniqueName("e2e-doc-save-variants-content2");
    const content3 = uniqueName("e2e-doc-save-variants-content3");
    const content4 = uniqueName("e2e-doc-save-variants-content4");

    await test.step("Given a basic document with saved content exists", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      await editor.header.rename(docName);
      const field = await editor.getField("", 0);
      await field.fill(content1);
      await editor.editToolbar.save();
    });

    await test.step("When I reopen it and use Save & Clone", async () => {
      await pageWorkspace.searchFor(docName);
      await pageWorkspace.table.openRecord(docName);
      await pageDocument.editField("", 0);
      await pageDocumentEditor.isLoaded();
      await pageDocumentEditor.editToolbar.saveAndClone();
      await pageDocument.isLoaded();

      await expect.poll(() => pageDocument.header.getName()).toBe(`${docName}-copy`);
      const clonedContent = await pageDocument.getFieldViewContent("", 0);
      await expect(clonedContent).toHaveText(content1);

      await pageDocument.editField("", 0);
      await pageDocumentEditor.isLoaded();
      const clonedField = await pageDocumentEditor.getField("", 0);
      await clonedField.fill(content2);
      await pageDocumentEditor.editToolbar.saveAndClose();
    });

    await test.step("Then the original document keeps its own content, unaffected by the clone", async () => {
      await pageWorkspace.searchFor(docName);
      await pageWorkspace.table.openRecord(docName);
      await pageDocument.isLoaded();
      const content = await pageDocument.getFieldViewContent("", 0);
      await expect(content).toHaveText(content1);
    });

    const originalId = pageDocument.getId();

    await test.step("When I edit it and use Save & New, the edit is saved and I land on a different, fresh document", async () => {
      const field = await pageDocument.editField("", 0);
      await pageDocumentEditor.isLoaded();
      await field.fill(content3);
      await pageDocumentEditor.editToolbar.saveAndNew();
      await pageDocument.isLoaded();

      expect(pageDocument.getId()).not.toBe(originalId);
      const freshContent = await pageDocument.getFieldViewContent("", 0);
      await expect(freshContent).not.toContainText(content3);
      expect((await clientDocuments.getById(originalId)).fields[0].content).toContain(content3);
    });

    await test.step("When I edit it again and use Save & View, the view shows the saved edit", async () => {
      await pageWorkspace.searchFor(docName);
      await pageWorkspace.table.openRecord(docName);
      const field = await pageDocument.editField("", 0);
      await pageDocumentEditor.isLoaded();
      await field.fill(content4);
      const viewed = await pageDocumentEditor.saveAndView();

      expect(viewed.getId()).toBe(originalId);
      const content = await viewed.getFieldViewContent("", 0);
      await expect(content).toHaveText(content4);
      expect((await clientDocuments.getById(originalId)).fields[0].content).toContain(content4);
    });
  });

  test("As a user, cancelling an edit reverts the document to its last-saved content and discards the unsaved change", async ({
    pageWorkspace,
    pageDocument,
    pageDocumentEditor,
  }) => {
    const docName = uniqueName("e2e-doc-cancel-edit");
    const firstContent = uniqueName("e2e-doc-cancel-edit-first");
    const otherContent = uniqueName("e2e-doc-cancel-edit-other");

    await test.step("Given a basic document with saved content exists", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      await editor.header.rename(docName);
      const field = await editor.getField("", 0);
      await field.fill(firstContent);
      await editor.editToolbar.saveAndClose();
    });

    await test.step("When I reopen it, change its content, and cancel and confirm", async () => {
      await pageWorkspace.searchFor(docName);
      await pageWorkspace.table.openRecord(docName);
      await pageDocument.editField("", 0);
      await pageDocumentEditor.isLoaded();
      const field = await pageDocumentEditor.getField("", 0);
      await field.fill(otherContent);
      await pageDocumentEditor.editToolbar.cancel();
      await pageDocument.isLoaded();
    });

    await test.step("Then the field reverts to the last-saved content, not the discarded edit", async () => {
      const content = await pageDocument.getFieldViewContent("", 0);
      await expect(content).toHaveText(firstContent);
    });

    await test.step("And cancelling but choosing to stay keeps the unsaved edit in place", async () => {
      await pageDocument.editField("", 0);
      await pageDocumentEditor.isLoaded();
      const field = await pageDocumentEditor.getField("", 0);
      await field.fill(otherContent);
      await pageDocumentEditor.editToolbar.cancelAndStay();
      expect(await field.getText()).toBe(otherContent);
    });
  });

  test("As a user whose autosave is refused because another user took the lock, I can copy everything I typed since", async ({
    page,
    pageWorkspace,
  }) => {
    const sentObjective = uniqueName("e2e-objective-sent");
    const typedLater = "-typed-later";
    const methodText = uniqueName("e2e-method-typed-later");

    // Hold the autosave in flight, as when another user takes the lock while it is being sent.
    const held = holdAutosaves(page);
    await held.install();
    held.arm();

    await pageWorkspace.open();
    const doc = await pageWorkspace.createDocumentFromForm(MULTI_FIELD_FORM);
    const objective = await doc.editField("Objective", 0);
    await objective.fill(sentObjective);
    const objectiveRequest = await held.take("", sentObjective);

    await test.step("While that autosave is in flight, I type more in the field and in another field", async () => {
      await objective.body.pressSequentially(typedLater);
      const method = await doc.editField("Method", 0);
      await method.fill(methodText);
    });

    await objectiveRequest.answer(AUTOSAVE_REFUSED);

    const unsavedText = page.getByRole("textbox", { name: "Unsaved text" });
    await expect(unsavedText).toBeVisible();
    const copied = await unsavedText.inputValue();
    expect(copied).toContain(`Objective\n${sentObjective}${typedLater}`);
    expect(copied).toContain(`Method\n${methodText}`);
  });

  test("As a user whose autosave is refused, the copy box holds every unsaved value of the batch: a number I am still typing, a rejected value and one still in flight", async ({
    page,
    clientForms,
    clientDocuments,
    pageWorkspace,
    componentDocumentFields,
  }) => {
    const form = await clientForms.create({
      name: uniqueName("AutosaveRefusalForm"),
      fields: [
        { name: "Notes", type: "Text" },
        { name: "Amount", type: "Number" },
        { name: "Label", type: "String" },
        { name: "Count", type: "Number" },
      ],
    });
    const document = await clientDocuments.create({
      name: uniqueName("AutosaveRefusalDocument"),
      form: { id: form.id },
    });
    const fieldId = (name: string) => String(document.fields.find((f) => f.name === name)?.id);
    const notesText = uniqueName("e2e-notes-sent");
    const labelText = uniqueName("e2e-label-rejected");
    const held = holdAutosaves(page);
    await held.install();

    const doc = await pageWorkspace.openDocument(document.id);
    const notes = await doc.editField("Notes", 0);
    // Autosave runs every 10 s; editing right after one completes puts these fields in the next batch.
    const firstAutosave = page.waitForResponse("**/ajax/autosaveField");
    await notes.fill(uniqueName("e2e-notes-saved"));
    await firstAutosave;
    held.arm();
    await notes.fill(notesText);
    const amount = await componentDocumentFields.openInput("Amount");
    await amount.fill("7");
    await amount.press("Tab");
    const label = await componentDocumentFields.openInput("Label");
    await label.fill(labelText);
    await label.press("Tab");
    const notesRequest = await held.take(fieldId("Notes"));
    const amountRequest = await held.take(fieldId("Amount"));
    const labelRequest = await held.take(fieldId("Label"));

    await test.step("Label's autosave comes back as a validation error before the refusal", async () => {
      await labelRequest.answer({ json: { data: null, errorMsg: { errorMessages: ["Rejected by validation"] } } });
      await page.getByRole("button", { name: "Ok", exact: true }).click();
    });

    await test.step("While Notes and Amount are in flight, I type a number and keep the field focused", async () => {
      const count = await componentDocumentFields.openInput("Count");
      await count.click();
      await count.pressSequentially("42");
      await expect(count).toBeFocused();
    });

    await notesRequest.answer(AUTOSAVE_REFUSED);
    const unsavedText = page.getByRole("textbox", { name: "Unsaved text" });
    await expect(unsavedText).toBeVisible();
    const expectAllValues = async () => {
      const copied = await unsavedText.inputValue();
      expect(copied).toContain(`Notes\n${notesText}`);
      expect(copied).toContain("Amount\n7");
      expect(copied).toContain(`Label\n${labelText}`);
      expect(copied).toContain("Count\n42");
    };
    // Amount's response has not arrived yet, so the box must already hold it when it first opens.
    await expectAllValues();

    await amountRequest.answer({ status: 500, body: "" });
    await expectAllValues();
  });

  test("As a user whose autosave is refused, the copy box holds a newer value whose autosave is still in flight after an older one was saved", async ({
    page,
    clientForms,
    clientDocuments,
    pageWorkspace,
    componentDocumentFields,
  }) => {
    const form = await clientForms.create({
      name: uniqueName("AutosaveOverlapForm"),
      fields: [
        { name: "Notes", type: "Text" },
        { name: "Amount", type: "Number" },
        { name: "Label", type: "String" },
      ],
    });
    const document = await clientDocuments.create({
      name: uniqueName("AutosaveOverlapDocument"),
      form: { id: form.id },
    });
    const fieldId = (name: string) => String(document.fields.find((f) => f.name === name)?.id);
    const notesText = uniqueName("e2e-notes-sent");
    const held = holdAutosaves(page);
    await held.install();

    const doc = await pageWorkspace.openDocument(document.id);
    const notes = await doc.editField("Notes", 0);
    // Autosave runs every 10 s; editing right after one completes puts these fields in the next batch.
    const firstAutosave = page.waitForResponse("**/ajax/autosaveField");
    await notes.fill(uniqueName("e2e-notes-saved"));
    await firstAutosave;
    held.arm();
    await notes.fill(notesText);
    const amount = await componentDocumentFields.openInput("Amount");
    await amount.fill("7");
    await amount.press("Tab");
    const label = await componentDocumentFields.openInput("Label");
    await label.fill(uniqueName("e2e-label"));
    await label.press("Tab");
    const notesRequest = await held.take(fieldId("Notes"));
    const amount7 = await held.take(fieldId("Amount"), "7");

    // A failed request ends its batch early, so the next batch starts while Notes and Amount 7 are pending.
    await (await held.take(fieldId("Label"))).answer({ status: 500, body: "" });
    await page.getByRole("button", { name: "Ok", exact: true }).click();
    const amountAgain = await componentDocumentFields.openInput("Amount");
    await amountAgain.fill("8");
    await amountAgain.press("Tab");
    const amount8 = await held.take(fieldId("Amount"), "8");

    await amount7.answer({ json: { data: true } });
    await notesRequest.answer(AUTOSAVE_REFUSED);

    const unsavedText = page.getByRole("textbox", { name: "Unsaved text" });
    await expect(unsavedText).toBeVisible();
    // The request for 8 has not been answered yet, so the box must already hold it.
    expect(await unsavedText.inputValue()).toContain("Amount\n8");
    expect(await unsavedText.inputValue()).toContain(`Notes\n${notesText}`);
    await amount8.answer({ status: 500, body: "" });
    await expect(unsavedText).toHaveValue(/Amount\n8/);
  });

  for (const firstRequest of ["still in flight", "already saved"] as const) {
    test(`As a user whose autosave is refused, the copy box holds text I edited again after closing the field, with its first autosave ${firstRequest}`, async ({
      page,
      clientForms,
      clientDocuments,
      pageWorkspace,
      componentDocumentFields,
    }) => {
      const form = await clientForms.create({
        name: uniqueName("AutosaveReeditForm"),
        fields: [
          { name: "Notes", type: "Text" },
          { name: "Amount", type: "Number" },
        ],
      });
      const document = await clientDocuments.create({
        name: uniqueName("AutosaveReeditDocument"),
        form: { id: form.id },
      });
      const fieldId = (name: string) => String(document.fields.find((f) => f.name === name)?.id);
      const firstText = uniqueName("e2e-notes-first");
      const secondText = uniqueName("e2e-notes-second");
      const held = holdAutosaves(page);
      await held.install();

      const doc = await pageWorkspace.openDocument(document.id);
      const notes = await doc.editField("Notes", 0);
      // Autosave runs every 10 s; editing right after one completes puts these fields in the next batch.
      const firstAutosave = page.waitForResponse("**/ajax/autosaveField");
      await notes.fill(uniqueName("e2e-notes-saved"));
      await firstAutosave;
      held.arm();
      await notes.fill(firstText);
      // opening another field closes the text editor and keeps its text as unsaved data
      const amount = await componentDocumentFields.openInput("Amount");
      await amount.fill("7");
      await amount.press("Tab");
      const notesFirst = await held.take(fieldId("Notes"), firstText);
      const amountRequest = await held.take(fieldId("Amount"));

      const notesAgain = await doc.editField("Notes", 0);
      await notesAgain.fill(secondText);
      await componentDocumentFields.openInput("Amount");
      if (firstRequest === "already saved") {
        await notesFirst.answer({ json: { data: true } });
      }
      await amountRequest.answer(AUTOSAVE_REFUSED);

      const unsavedText = page.getByRole("textbox", { name: "Unsaved text" });
      await expect(unsavedText).toBeVisible();
      expect(await unsavedText.inputValue()).toContain(`Notes\n${secondText}`);
    });
  }

  test("As a user, text I edit again after closing the field is autosaved last, also when its first autosave is saved in between", async ({
    page,
    clientForms,
    clientDocuments,
    pageWorkspace,
    componentDocumentFields,
  }) => {
    const form = await clientForms.create({
      name: uniqueName("AutosaveReeditOrderForm"),
      fields: [
        { name: "Notes", type: "Text" },
        { name: "Amount", type: "Number" },
      ],
    });
    const document = await clientDocuments.create({
      name: uniqueName("AutosaveReeditOrderDocument"),
      form: { id: form.id },
    });
    const fieldId = (name: string) => String(document.fields.find((f) => f.name === name)?.id);
    const firstText = uniqueName("e2e-notes-first");
    const secondText = uniqueName("e2e-notes-second");
    const notesSent: string[] = [];
    page.on("request", (request) => {
      if (!request.url().includes("/ajax/autosaveField")) return;
      const sent = new URLSearchParams(request.postData() ?? "");
      if (sent.get("fieldId") === fieldId("Notes")) notesSent.push(sent.get("dataValue") ?? "");
    });
    const held = holdAutosaves(page);
    await held.install();

    const doc = await pageWorkspace.openDocument(document.id);
    const notes = await doc.editField("Notes", 0);
    // Autosave runs every 10 s; editing right after one completes puts these fields in the next batch.
    const firstAutosave = page.waitForResponse("**/ajax/autosaveField");
    await notes.fill(uniqueName("e2e-notes-saved"));
    await firstAutosave;
    held.arm();
    await notes.fill(firstText);
    // opening another field closes the text editor and keeps its text as unsaved data
    const amount = await componentDocumentFields.openInput("Amount");
    await amount.fill("7");
    await amount.press("Tab");
    const notesFirst = await held.take(fieldId("Notes"), firstText);
    const amountRequest = await held.take(fieldId("Amount"));

    const notesAgain = await doc.editField("Notes", 0);
    await notesAgain.fill(secondText);
    await componentDocumentFields.openInput("Amount");
    held.disarm();
    await notesFirst.answer({ json: { data: true } });
    await amountRequest.answer({ json: { data: true } });

    // later autosaves reach the server; one more Amount change marks a batch after the second text was sent
    await expect.poll(() => notesSent.some((value) => value.includes(secondText))).toBe(true);
    const amountAgain = await componentDocumentFields.openInput("Amount");
    const amount9Saved = page.waitForResponse(
      (response) =>
        response.url().includes("/ajax/autosaveField") &&
        response.request().postData()?.includes("dataValue=9") === true,
    );
    await amountAgain.fill("9");
    await amountAgain.press("Tab");
    await amount9Saved;
    const afterSecond = notesSent.slice(notesSent.findIndex((value) => value.includes(secondText)) + 1);
    expect(
      afterSecond.filter((value) => value.includes(firstText)),
      "the older text must not be autosaved last",
    ).toEqual([]);
  });

  test("As a user, I can save and read back non-UTF characters and symbols in a field", async ({
    pageWorkspace,
    pageDocument,
  }) => {
    const docName = uniqueName("e2e-doc-utf-symbols");
    const text = "é ę ś à ö ñ 漢 こ جيد © ® € £ µ ¥ ∑";

    await test.step("Given a basic document with non-UTF/symbol content exists", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      await editor.header.rename(docName);
      const field = await editor.getField("", 0);
      await field.fill(text);
      await editor.editToolbar.saveAndClose();
    });

    await test.step("Then reopening it shows the same content", async () => {
      await pageWorkspace.searchFor(docName);
      await pageWorkspace.table.openRecord(docName);
      await pageDocument.isLoaded();
      const content = await pageDocument.getFieldViewContent("", 0);
      expect((await content.innerText()).trim()).toBe(text);
    });
  });

  test("As a user, I can insert a video file from Gallery into a document", async ({ pageWorkspace, clientFiles }) => {
    const fileName = `${alphaNumericUnique("e2eDocVideo")}.mp4`;

    const file = await test.step("Given a video file exists in Gallery", () =>
      clientFiles.uploadFile({ name: fileName, mimeType: "video/mp4", buffer: Buffer.from("e2e-fake-video") }));

    await test.step("When I insert it into a new document's field", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      const field = await editor.getField("", 0);
      const picker = await editor.openGalleryPicker();
      await picker.goToSection("Videos");
      await picker.openFolder("Api Inbox");
      await picker.selectItem(fileName);
      await picker.add();

      await test.step("Then the video appears as an attachment in the field", async () => {
        await expect(field.attachmentIcon).toBeVisible();
        await expect(field.attachmentName(fileName)).toBeVisible();
      });

      await test.step("And the saved document still links the video after reloading", async () => {
        const saved = await editor.saveAndView();
        await saved.reload();
        const content = await saved.getFieldViewContent("", 0);
        // Audio/video attachments get their own player (mediaPlayerHTML.vm) instead of a Download link.
        await expect(content.getByRole("link", { name: fileName, exact: true })).toHaveAttribute(
          "href",
          `/Streamfile/${file.id}`,
        );
      });
    });
  });

  test("As a user, I can download an FLV video inserted from Gallery", async ({ pageWorkspace, clientFiles }) => {
    const fileName = `${alphaNumericUnique("e2eDocFlv")}.flv`;

    const file = await test.step("Given an FLV video exists in Gallery", () =>
      clientFiles.uploadFile({ name: fileName, mimeType: "video/x-flv", buffer: Buffer.from("e2e-fake-flv") }));

    await test.step("When I insert it into a new document's field and view the saved document", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      const picker = await editor.openGalleryPicker();
      await picker.goToSection("Videos");
      await picker.openFolder("Api Inbox");
      await picker.selectItem(fileName);
      await picker.add();
      const saved = await editor.saveAndView();
      await saved.reload();
      const content = await saved.getFieldViewContent("", 0);

      await test.step("Then it is offered as a download instead of a Flash player", async () => {
        await expect(content.getByText(fileName, { exact: true })).toBeVisible();
        await expect(content.getByRole("link", { name: "Download", exact: true })).toHaveAttribute(
          "href",
          `/Streamfile/${file.id}`,
        );
        await expect(content.getByText("Player not available")).toHaveCount(0);
      });
    });
  });

  test("As a user, I can download an FLV video saved with the legacy Flash player markup", async ({
    pageWorkspace,
    clientFiles,
    clientDocuments,
  }) => {
    const fileName = `${alphaNumericUnique("e2eDocLegacyFlv")}.flv`;
    const file = await clientFiles.uploadFile({
      name: fileName,
      mimeType: "video/x-flv",
      buffer: Buffer.from("e2e-fake-flv"),
    });
    // The mediaPlayerHTML.vm markup that inserting an FLV produced before RSDEV-1405.
    const legacyFlvHtml = `<div class="attachmentDiv mceNonEditable" id="attachmentDiv_${file.id}">
<img id="0-${file.id}" class="videoDropped attachmentIcon" src="/images/icons/flv.png" data-video="${file.id},${fileName},flv" height="32" width="32"/>
<div class="mediaDiv" style="border:1px solid; padding:3px; margin: 3px"><div class="videoTemp" id="videoContainer_${file.id}_1">Player not available</div></div>
<p class="attachmentP"><a id="attachOnText_${file.id}" data-type="Miscellaneous" href="/Streamfile/${file.id}" target="_blank">${fileName}</a></p>
<div class="attachmentInfoDiv" id="attachmentInfoDiv_${file.id}"><img class="attachmentInfoIcon" src="/images/getInfo12.png"/></div>
</div>`;
    const doc = await test.step("Given a document holding an FLV with the legacy Flash player markup", () =>
      clientDocuments.create({ name: uniqueName("e2e-doc-legacy-flv"), fields: [{ content: legacyFlvHtml }] }));

    const viewed = await test.step("When I view the document", () => pageWorkspace.openDocument(doc.id));

    await test.step("Then the FLV is offered as a download instead of the dead player", async () => {
      const content = await viewed.getFieldViewContent("", 0);
      await expect(content.getByText(fileName, { exact: true })).toBeVisible();
      await expect(content.getByRole("link", { name: "Download", exact: true })).toHaveAttribute(
        "href",
        `/Streamfile/${file.id}`,
      );
      await expect(content.getByText("Player not available")).toHaveCount(0);
    });
  });

  test("As a user, I can insert a document file from Gallery, and it stays non-editable alongside typed text", async ({
    pageWorkspace,
    clientFiles,
  }) => {
    const fileName = `${alphaNumericUnique("e2eDocAttachment")}.txt`;
    const surroundingText = alphaNumericUnique("TextOutsideAttachment");
    const file = await clientFiles.uploadFile({
      name: fileName,
      mimeType: "text/plain",
      buffer: Buffer.from("e2e file content"),
    });

    await test.step("When I insert it into a new document's field", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      const field = await editor.getField("", 0);
      const picker = await editor.openGalleryPicker();
      await picker.goToSection("Documents");
      await picker.openFolder("Api Inbox");
      await picker.selectItem(fileName);
      await picker.add();
      await expect(field.attachmentName(fileName)).toHaveAttribute("href", `/Streamfile/${file.id}`);
      await expect(field.attachment(fileName)).toHaveAttribute("contenteditable", "false");

      await test.step("Then typing more text leaves the attachment in place", async () => {
        await field.typeAtEnd(surroundingText);
        await expect(field.attachmentIcon).toHaveCount(1);
        await expect.poll(() => field.getText()).toContain(surroundingText);
        await expect(field.attachment(fileName)).not.toContainText(surroundingText);
      });

      const saved = await editor.saveAndView();
      await saved.reload();
      const content = await saved.getFieldViewContent("", 0);
      await expect(content.getByText(fileName, { exact: true })).toBeVisible();
      await expect(content.getByRole("link", { name: "Download", exact: true })).toHaveAttribute(
        "href",
        `/Streamfile/${file.id}`,
      );
      await expect(content.getByText(surroundingText, { exact: true })).toBeVisible();
      const reopened = await saved.editField("", 0);
      await expect(reopened.attachment(fileName)).toHaveAttribute("contenteditable", "false");
      await expect(reopened.attachment(fileName)).not.toContainText(surroundingText);
    });
  });

  test("As a user, I can save a document as a template and create a new document from it", async ({
    pageWorkspace,
    clientDocuments,
  }) => {
    const docName = uniqueName("e2e-doc-template-source");
    const templateName = uniqueName("e2e-doc-template");
    const newDocName = uniqueName("e2e-doc-from-template");
    const content = alphaNumericUnique("e2eDocTemplateContent");

    await test.step("Given a document with content, saved as a template", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      await editor.header.rename(docName);
      const field = await editor.getField("", 0);
      await field.fill(content);
      await editor.editToolbar.save();
      expect((await clientDocuments.getById(editor.getId())).fields[0].content).toContain(content);
      await editor.editToolbar.saveAsTemplate(templateName, ["Data"]);
      await editor.editToolbar.saveAndClose();
    });

    await test.step("When I create a new document from that template", async () => {
      await pageWorkspace.open();
      const created = await pageWorkspace.createDocumentFromTemplate(templateName, newDocName);

      await test.step("Then the included field retains the source document's saved content", async () => {
        const field = await created.getField("", 0);
        expect(await field.getText()).toContain(content);
        const saved = await created.saveAndView();
        await saved.reload();
        await expect(await saved.getFieldViewContent("", 0)).toContainText(content);
      });
    });
  });

  test("As a user, I can insert a math equation into a document and read it back after saving", async ({
    pageWorkspace,
    pageDocument,
  }) => {
    const docName = uniqueName("e2e-doc-equation");
    const latex = "x^2 * \\sqrt{y}";

    await test.step("Given a document with an inserted equation", async () => {
      await pageWorkspace.open();
      const editor = await pageWorkspace.createBasicDocument();
      await editor.header.rename(docName);
      const field = await editor.getField("", 0);
      await field.insertEquation(latex);
      await editor.editToolbar.saveAndClose();
    });

    await test.step("Then reopening it shows the same equation source", async () => {
      await pageWorkspace.searchFor(docName);
      await pageWorkspace.table.openRecord(docName);
      await pageDocument.isLoaded();
      await expect(await pageDocument.equationInField("", 0)).toHaveAttribute("data-equation", latex);
    });
  });
});

dynamicUserTest.describe("Document view modes, signing, permissions, and exports", () => {
  dynamicUserTest(
    "As a user, toggling 'Show last modified date' reveals or hides a last-modified timestamp for each field",
    async ({ pageWorkspace, pageDocument }) => {
      const docName = uniqueName("e2e-doc-modification-date");

      await dynamicUserTest.step("Given an Experiment-form document with an edited field", async () => {
        await pageWorkspace.open();
        const doc = await pageWorkspace.createDocumentFromForm(MULTI_FIELD_FORM);
        await doc.rename(docName);
        const field = await doc.editField("Method", 0);
        await field.fill(alphaNumericUnique("e2eModDateContent"));
        await field.saveAndFinishEditing();
      });

      await dynamicUserTest.step("Then no last-modified date is shown by default", async () => {
        await pageWorkspace.searchFor(docName);
        await pageWorkspace.table.openRecord(docName);
        await pageDocument.isLoaded();

        await expect(pageDocument.lastModifiedDates.filter({ visible: true })).toHaveCount(0);
      });

      await dynamicUserTest.step("When I enable 'Show last modified date'", async () => {
        await pageDocument.header.showLastModifiedCheckbox.check();
      });

      await dynamicUserTest.step("Then a last-modified date appears for the document's fields", async () => {
        await expect(pageDocument.lastModifiedDates.first()).toBeVisible();
      });

      await dynamicUserTest.step("When I disable it again", async () => {
        await pageDocument.header.showLastModifiedCheckbox.uncheck();
      });

      await dynamicUserTest.step("Then the last-modified dates are hidden again", async () => {
        await expect(pageDocument.lastModifiedDates.filter({ visible: true })).toHaveCount(0);
      });
    },
  );

  dynamicUserTest(
    "As a user, documents and notebook entries open in edit or view mode as appropriate when created",
    async ({ pageWorkspace, pageDocument, pageNotebook }) => {
      await dynamicUserTest.step(
        "A basic document opens in edit mode when created, then view mode on reopen",
        async () => {
          await pageWorkspace.open();
          const editor = await pageWorkspace.createBasicDocument();
          await expect(pageDocument.editingStatus).toBeVisible();
          const docName = uniqueName("e2e-doc-opens-basic");
          await editor.header.rename(docName);
          await editor.editToolbar.saveAndClose();

          await pageWorkspace.searchFor(docName);
          await pageWorkspace.table.openRecord(docName);
          await pageDocument.isLoaded();
          await expect(pageDocument.editingStatus).toBeHidden();
        },
      );

      await dynamicUserTest.step(
        "An Experiment-form document opens in view mode when created via 'Choose a form'",
        async () => {
          await pageWorkspace.open();
          await pageWorkspace.createDocumentFromForm(MULTI_FIELD_FORM);
          await expect(pageDocument.editingStatus).toBeHidden();
        },
      );

      await dynamicUserTest.step("A notebook entry opens in edit mode when created", async () => {
        await pageWorkspace.open();
        await pageWorkspace.createNotebook(uniqueName("e2e-doc-opens-nb"));
        const entry = await pageNotebook.addEntry();
        await expect(pageDocument.editingStatus).toBeVisible();
        await entry.editToolbar.saveAndClose();
      });
    },
  );

  dynamicUserTest(
    "As a user, the Sign button is hidden from a non-owner, a wrong password is rejected, the signed content is checksum-verified and rename-locked, and a witness can decline or confirm",
    async ({ flowDocumentSession, appUser, pageWorkspace, pageDocument, clientSysadmin }) => {
      dynamicUserTest.setTimeout(120_000);
      const groupName = uniqueName("e2e-doc-sign-group");
      const docName = uniqueName("e2e-doc-sign");
      const declineReason = alphaNumericUnique("e2eDocSignDeclineReason");

      const { ownerUser, decliningWitnessUser } = await dynamicUserTest.step(
        "Given a document owner and a second witness exist in the same lab group as me (the PI)",
        async () => {
          const owner = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eDocSignOwner", "DocSignOwner");
          const decliningWitness = await createDynamicUser(
            clientSysadmin,
            "ROLE_USER",
            "e2eDocSignDecline",
            "DocSignDecline",
          );
          await clientSysadmin.createGroup({
            displayName: groupName,
            type: "LAB_GROUP",
            users: [
              { username: appUser.username, roleInGroup: "PI" },
              { username: owner.username, roleInGroup: "DEFAULT" },
              { username: decliningWitness.username, roleInGroup: "DEFAULT" },
            ],
          });
          return { ownerUser: owner, decliningWitnessUser: decliningWitness };
        },
      );

      const owner = await flowDocumentSession(ownerUser);
      const decliningWitnessSession = await flowDocumentSession(decliningWitnessUser);

      await dynamicUserTest.step(
        "When the owner creates a document with content and shares it with the group",
        async () => {
          await owner.workspace.open();
          const editor = await owner.workspace.createBasicDocument();
          await editor.header.rename(docName);
          const field = await editor.getField("", 0);
          await field.fill(alphaNumericUnique("e2eDocSignContent"));
          await editor.editToolbar.saveAndClose();

          await owner.workspace.shareRecord(docName, { recipient: groupName, permission: "EDIT" });
        },
      );

      await dynamicUserTest.step("Then the Sign button is hidden from me, a non-owner group member", async () => {
        await pageWorkspace.searchFor(docName);
        await pageWorkspace.table.openRecord(docName);
        await pageDocument.isLoaded();
        await expect(pageDocument.toolbar.signButton).toBeHidden();
      });

      await dynamicUserTest.step(
        "When the owner attempts to sign with the wrong password, then retries with the correct one",
        async () => {
          await owner.workspace.searchFor(docName);
          await owner.workspace.table.openRecord(docName);
          await owner.document.isLoaded();
          const { dialog, alert } = await owner.document.signExpectingInvalidPassword("not-the-password", [
            appUser.username,
            decliningWitnessUser.username,
          ]);
          await expect(alert.message).toContainText("Invalid password");
          await alert.confirm();
          await expect(owner.document.signedStatus).toHaveCount(0);

          await dialog.retryWithPassword(ownerUser.password);
          await expect(owner.document.signedStatus.first()).toBeVisible();
        },
      );

      await dynamicUserTest.step(
        "Then the signature status, content checksum, signed icon, and rename lock all reflect the signature",
        async () => {
          await expect(owner.document.signedAwaitingWitnessStatus).toBeVisible();
          const statusMessage = await owner.document.openSignatureStatusMessage();
          await expect(statusMessage).toContainText(`This document was signed by ${ownerUser.fullName}`);

          const checksumLabel = await owner.document.showSignatureChecksum();
          await expect(checksumLabel).toContainText("SHA-256 checksum of the signed content");
          await expect(await owner.document.verifySignatureChecksum()).toBeVisible();

          await owner.workspace.searchFor(docName);
          await expect(owner.workspace.table.signedIcon(docName)).toBeVisible();
          await owner.workspace.table.selectRecord(docName);
          const renameDialog = await owner.workspace.selectionBar.renameExpectingRejection(`${docName}-renamed`);
          const renameError = owner.toasts.byVariant("error", "");
          await owner.toasts.expandSubMessages(renameError);
          await expect(renameError).toContainText(
            "The document could not be renamed. It may be signed or locked for editing.",
          );
          await renameDialog.cancel();
          await owner.workspace.searchFor(docName);
          await expect(owner.workspace.table.row(docName)).toBeVisible();
        },
      );

      await dynamicUserTest.step(
        "When the second witness opens the signing request message and declines with a reason, they can no longer witness it",
        async () => {
          await decliningWitnessSession.workspace.open();
          const messages = await decliningWitnessSession.workspace.openReceivedMessages();
          await expect(messages.messagesWithSubject("Witness document signing request")).toHaveCount(1);
          await messages.openLinkedRecord(docName);
          await decliningWitnessSession.document.isLoaded();
          await decliningWitnessSession.document.declineWitness(decliningWitnessUser.password, declineReason);
          await expect(decliningWitnessSession.document.signedAwaitingWitnessStatus).toBeVisible();
          await expect(decliningWitnessSession.document.toolbar.witnessButton).toBeHidden();
        },
      );

      await dynamicUserTest.step(
        "Then the owner sees the decline and a notification naming the declining witness and reason",
        async () => {
          await owner.workspace.searchFor(docName);
          await owner.workspace.table.openRecord(docName);
          await owner.document.isLoaded();
          await expect(
            owner.document.statusText(`Declined witness requests: ${decliningWitnessUser.fullName}.`),
          ).toBeVisible();

          await owner.notifications.open();
          await expect(owner.notifications.row("has declined to witness your signature", declineReason)).toBeVisible();
        },
      );

      await dynamicUserTest.step(
        "When I, the remaining witness, open the request and confirm the signature",
        async () => {
          await pageWorkspace.open();
          await pageWorkspace.openMessageLinkedDocument(docName);
          await expect(await pageDocument.showSignatureChecksum()).toContainText(
            "SHA-256 checksum of the signed content",
          );
          await expect(await pageDocument.verifySignatureChecksum()).toBeVisible();
          await expect(pageDocument.toolbar.witnessButton).toBeVisible();
          await pageDocument.witness(appUser.password);
        },
      );

      await dynamicUserTest.step("Then the document is fully witnessed, for both the owner and me", async () => {
        await expect(pageDocument.witnessedStatus).toBeVisible();

        await owner.workspace.searchFor(docName);
        await owner.workspace.table.openRecord(docName);
        await owner.document.isLoaded();
        await expect(owner.document.witnessedStatus).toBeVisible();
      });
    },
  );

  dynamicUserTest(
    "As a user, I can export a document to PDF from the document view",
    async ({ pageWorkspace, pageGallery, componentExportWizard }) => {
      const docName = uniqueName("e2e-doc-export");
      const content = alphaNumericUnique("e2eDocExportContent");

      const doc = await dynamicUserTest.step("Given an Experiment-form document with content exists", async () => {
        await pageWorkspace.open();
        const created = await pageWorkspace.createDocumentFromForm(MULTI_FIELD_FORM);
        await created.rename(docName);
        const field = await created.editField("Method", 0);
        await field.fill(content);
        await field.saveAndFinishEditing();
        return created;
      });

      await dynamicUserTest.step("When I export it as PDF from the document view", async () => {
        await pageWorkspace.open();
        await pageWorkspace.table.openRecord(docName);
        await doc.isLoaded();

        await expect(async () => {
          await doc.toolbar.actions.exportButton.click();
          await componentExportWizard.waitForOpen();
        }).toPass({ timeout: 15_000 });
        await componentExportWizard.selectFormat("pdf");
        await componentExportWizard.next();
        await componentExportWizard.fillFileName(docName);
        await componentExportWizard.submit();
      });

      await dynamicUserTest.step(
        "Then a new PDF appears in Gallery > Exports, containing the document's content",
        async () => {
          const fileName = `${docName}.pdf`;
          await expect
            .poll(
              async () => {
                await pageGallery.openInSection("Exports");
                return pageGallery.fileCell(fileName).isVisible();
              },
              { timeout: 45_000 },
            )
            .toBe(true);
          const text = await pageGallery.downloadAndExtractText(fileName);
          expect(text).toContain(content);
        },
      );
    },
  );

  dynamicUserTest(
    "As a user, the Delete button is hidden from a document I don't own, even as the group's PI with Edit permission",
    async ({ flowDocumentSession, appUser, pageWorkspace, pageDocument, clientSysadmin }) => {
      const docName = uniqueName("e2e-doc-delete-visibility");
      const groupName = uniqueName("e2e-doc-delete-visibility-group");

      const { owner, otherMemberUser } = await dynamicUserTest.step(
        "Given a plain member owns a document shared with our lab group at Edit permission",
        async () => {
          const ownerUser = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eDelVisOwner", "DelVisOwner");
          const other = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eDelVisMember", "DelVisMember");
          await clientSysadmin.createGroup({
            displayName: groupName,
            type: "LAB_GROUP",
            users: [
              { username: appUser.username, roleInGroup: "PI" },
              { username: ownerUser.username, roleInGroup: "DEFAULT" },
              { username: other.username, roleInGroup: "DEFAULT" },
            ],
          });
          const ownerSession = await flowDocumentSession(ownerUser);
          await ownerSession.documents.create({ name: docName, fields: [{ content: "Owned by a plain member" }] });
          await ownerSession.workspace.shareRecord(docName, { recipient: groupName, permission: "EDIT" });
          return { owner: ownerSession, otherMemberUser: other };
        },
      );

      await dynamicUserTest.step("Then the owner sees the Delete button", async () => {
        await owner.workspace.searchFor(docName);
        await owner.workspace.table.openRecord(docName);
        await owner.document.isLoaded();
        await expect(owner.document.toolbar.actions.deleteButton).toBeVisible();
      });

      await dynamicUserTest.step("And it's hidden from me, the group's PI, who doesn't own it", async () => {
        await pageWorkspace.searchFor(docName);
        await pageWorkspace.table.openRecord(docName);
        await pageDocument.isLoaded();
        await expect(pageDocument.toolbar.actions.deleteButton).toBeHidden();
      });

      await dynamicUserTest.step("And it's hidden from another non-owner group member", async () => {
        const member = await flowDocumentSession(otherMemberUser);
        await member.workspace.searchFor(docName);
        await member.workspace.table.openRecord(docName);
        await member.document.isLoaded();
        await expect(member.document.toolbar.actions.deleteButton).toBeHidden();
      });
    },
  );
});
