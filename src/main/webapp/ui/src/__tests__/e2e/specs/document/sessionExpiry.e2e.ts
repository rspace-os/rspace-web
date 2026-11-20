import { expect } from "@playwright/test";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { DocumentEditorPage } from "@/__tests__/e2e/pageObjects/document/DocumentEditorPage";
import { uniqueName } from "@/__tests__/e2e/testData";

const SESSION_ENDED = {
  status: 403,
  contentType: "application/problem+json",
  body: JSON.stringify({
    type: "https://researchspace.com/problems/session-ended",
    title: "Session ended",
    status: 403,
  }),
};

test("Document edits survive expiry and can be saved after signing in again", async ({
  appUser,
  context,
  page,
  pageDocument,
  pageWorkspace,
}) => {
  await pageWorkspace.open();
  const document = await pageWorkspace.createBasicDocument();
  const field = await document.getField("", 0);
  const unsavedText = "Unsaved result: 4.25 mg/mL (repeat #2).";

  // End the session without executing logout.jsp, so only the failed request notifies the editor.
  expect((await context.request.get("/logout")).ok()).toBe(true);

  const requests: string[] = [];
  page.on("request", (request) => {
    const match = new URL(request.url()).pathname.match(/\/structuredDocument\/ajax\/([^/]+)$/);
    if (match) requests.push(match[1]);
  });
  const failedAutosave = page.waitForResponse(
    (response) => response.url().endsWith("/ajax/autosaveField") && response.status() === 403,
  );
  await field.fill(unsavedText);
  await document.editToolbar.saveMenuButton.click();
  await page.getByRole("menuitem", { name: "Save", exact: true }).click();
  await failedAutosave;

  const signIn = page.getByRole("button", { name: "Sign in", exact: true });
  await expect(signIn).toBeFocused();
  await expect(field.body).toHaveText(unsavedText);
  expect(requests).not.toContain("saveStructuredDocument");
  expect(requests).not.toContain("getUpdatedFields");

  const [loginTab] = await Promise.all([context.waitForEvent("page"), signIn.click()]);
  await loginTab.getByRole("textbox", { name: "Password" }).fill(appUser.password);
  await loginTab.getByRole("textbox", { name: "User" }).fill(appUser.username);
  await loginTab.getByRole("button", { name: "Log in" }).click();
  await loginTab.waitForURL("**/workspace**");
  await loginTab.close();

  await page.route("**/ajax/requestEdit", (route) => route.fulfill({ json: "CANNOT_EDIT_OTHER_EDITING" }), {
    times: 1,
  });
  requests.length = 0;
  await document.editToolbar.saveMenuButton.click();
  await page.getByRole("menuitem", { name: "Save", exact: true }).click();
  await expect(page.getByText(/it is currently being edited by/)).toBeVisible();
  await expect(field.body).toBeEditable();
  await expect(field.body).toHaveText(unsavedText);
  expect(requests).toContain("requestEdit");
  expect(requests).not.toContain("autosaveField");
  expect(requests).not.toContain("saveStructuredDocument");
  await page.getByRole("button", { name: "Ok", exact: true }).click();

  requests.length = 0;
  // The editor also lists problem details in Accept; successful responses must stay plain JSON.
  const relockResponse = page.waitForResponse(
    (response) => response.url().endsWith("/ajax/requestEdit") && response.ok(),
  );
  await document.editToolbar.saveAndView();
  expect.soft(await (await relockResponse).headerValue("content-type")).toMatch(/^application\/json/);
  await pageDocument.isLoaded();
  await expect(await pageDocument.getFieldViewContent("", 0)).toHaveText(unsavedText);
  const lockRequest = requests.indexOf("requestEdit");
  const autosaveRequest = requests.indexOf("autosaveField");
  const saveRequest = requests.indexOf("saveStructuredDocument");
  expect(lockRequest).toBeGreaterThanOrEqual(0);
  expect(autosaveRequest).toBeGreaterThan(lockRequest);
  expect(saveRequest).toBeGreaterThan(autosaveRequest);

  const reopened = await pageWorkspace.openDocument(document.getId());
  await expect(await reopened.getFieldViewContent("", 0)).toHaveText(unsavedText);
});

test("An expired session prompts sign-in when requesting the edit lock", async ({
  appUser,
  clientDocuments,
  context,
  page,
  pageWorkspace,
}) => {
  const document = await clientDocuments.create({
    name: "Session expiry before editing",
    fields: [{ content: "Saved before the session expired" }],
  });
  const viewedDocument = await pageWorkspace.openDocument(document.id);
  const viewedField = await viewedDocument.getFieldViewContent("", 0);

  // Let the header finish loading as the signed-in user before ending the session.
  await expect(page.getByRole("button", { name: "Account Menu" })).toBeEnabled();
  await expect(page.getByRole("link", { name: "Notifications" })).toBeVisible();

  // End the session without executing logout.jsp, so only the failed request notifies the editor.
  expect((await context.request.get("/logout")).ok()).toBe(true);

  const failedLock = page.waitForResponse(
    (response) => response.url().endsWith("/ajax/requestEdit") && response.status() === 403,
  );
  await viewedField.dblclick();
  const response = await failedLock;
  const lockParams = new URLSearchParams(response.request().postData() ?? "");
  expect.soft(lockParams.get("expectedUsername")).toBe(appUser.username);
  expect.soft(await response.request().headerValue("accept")).toContain("application/problem+json");
  expect
    .soft(await response.json())
    .toMatchObject({ type: "https://researchspace.com/problems/session-ended", status: 403 });
  const prompt = page.getByRole("alertdialog", { name: "Your session has expired" });
  await expect(prompt.getByRole("button", { name: "Sign in" })).toBeFocused();
});

test("An inline title stays pending when the signed-in account changes", async ({ page, pageWorkspace }) => {
  await pageWorkspace.open();
  const document = await pageWorkspace.createBasicDocument();
  await page.route(
    "**/ajax/rename",
    (route) =>
      route.fulfill({
        status: 403,
        contentType: "application/problem+json",
        body: JSON.stringify({
          type: "https://researchspace.com/problems/editor-account-changed",
          title: "Signed in as a different user",
          status: 403,
        }),
      }),
    { times: 1 },
  );

  const title = "Title from the original editor";
  await document.header.name.click();
  const titleInput = page.locator("#recordNameInHeaderEditor");
  await titleInput.fill(title);
  await titleInput.press("Enter");

  const prompt = page.getByRole("alertdialog", { name: "Your session has expired" });
  await expect(prompt.getByRole("button", { name: "Sign in" })).toBeFocused();
  await prompt.getByRole("button", { name: "Cancel" }).click();
  await expect(titleInput).toBeFocused();
  await expect(titleInput).toHaveValue(title);

  await document.editToolbar.saveAndView();
  await expect(document.header.name).toHaveText(title);
});

test("A rejected autosave is acknowledged and Save can proceed", async ({ page, pageWorkspace }) => {
  await pageWorkspace.open();
  const document = await pageWorkspace.createBasicDocument();
  const field = await document.getField("", 0);
  let autosaves = 0;
  await page.route("**/ajax/autosaveField", (route) => {
    autosaves++;
    return route.fulfill({
      json: { data: null, errorMsg: { errorMessages: ["The field is too large"] } },
    });
  });
  await field.fill("Invalid field content");
  const saved = page.waitForResponse(
    (response) => response.url().endsWith("/ajax/saveStructuredDocument") && response.ok(),
    { timeout: 10_000 },
  );
  await document.editToolbar.saveMenuButton.click();
  await page.getByRole("menuitem", { name: "Save", exact: true }).click();
  await expect(page.getByText("Errors: The field is too large")).toBeVisible();
  await saved;
  await page.getByRole("button", { name: "Ok", exact: true }).click();
  await document.editToolbar.saveAndView();
  expect(autosaves).toBe(1);
});

test("A late autosave failure from the ended session does not take a second edit lock", async ({
  clientDocuments,
  clientForms,
  componentDocumentFields,
  page,
  pageDocument,
  pageWorkspace,
}) => {
  const form = await clientForms.create({
    name: uniqueName("LateFailureForm"),
    fields: [
      { name: "First", type: "String", defaultValue: "first" },
      { name: "Second", type: "String", defaultValue: "second" },
    ],
  });
  const created = await clientDocuments.create({ name: uniqueName("LateFailure"), form: { id: form.id } });
  await pageWorkspace.openDocument(created.id);
  await componentDocumentFields.setInput("First", "first edit");
  await componentDocumentFields.setInput("Second", "second edit");
  // Send both fields in one periodic autosave batch, not one per timer tick.
  await page.evaluate(`clearInterval(autoSaveIntervalId); $("input[name='wasChanged']").val(true)`);

  let releaseLateFailure = () => {};
  const lateFailure = new Promise<void>((resolve) => {
    releaseLateFailure = resolve;
  });
  let autosaves = 0;
  await page.route("**/ajax/autosaveField", async (route) => {
    autosaves++;
    if (autosaves === 1) return route.fulfill(SESSION_ENDED);
    if (autosaves === 2) {
      await lateFailure;
      return route.fulfill(SESSION_ENDED);
    }
    return route.continue();
  });
  const requests: string[] = [];
  page.on("request", (request) => {
    const match = new URL(request.url()).pathname.match(/\/structuredDocument\/ajax\/([^/]+)$/);
    if (match) requests.push(match[1]);
  });

  await page.evaluate("void autosave()");
  const prompt = page.getByRole("alertdialog", { name: "Your session has expired" });
  await prompt.getByRole("button", { name: "Cancel" }).click();
  await expect.poll(() => autosaves).toBe(2);

  await new DocumentEditorPage(page).editToolbar.saveAndView();
  // Give a premature lock request time to be sent before the old batch settles.
  await page.waitForTimeout(1_000);
  expect(requests).not.toContain("requestEdit");
  releaseLateFailure();

  await pageDocument.isLoaded();
  await expect(await componentDocumentFields.value("Second")).toHaveText("second edit");
  expect(requests.filter((request) => request === "requestEdit")).toHaveLength(1);
  expect(requests.indexOf("saveStructuredDocument")).toBeGreaterThan(requests.indexOf("requestEdit"));
  await expect(prompt).toBeHidden();
});
