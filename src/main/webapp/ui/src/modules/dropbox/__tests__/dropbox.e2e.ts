import { expect } from "@playwright/test";
import { env } from "@/__tests__/e2e/env";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import { tags } from "@/__tests__/e2e/tags";

test.describe("Dropbox integration [real]", { tag: tags.APPS }, () => {
  test.skip(env.integrationMode !== "real", "there is no mock of the Dropbox chooser");

  test.beforeEach(async ({ flowSysadminConfig }) => {
    await flowSysadminConfig.ensureSetting("dropbox.available", "ALLOWED");
  });

  test.beforeEach(async ({ pageApps }) => {
    await pageApps.setEnabled("Dropbox", true);
  });

  // Dropbox puts a captcha after its sign-in form, so choosing a file can't be automated.
  test("As a user, I can open the Dropbox chooser from a document", async ({ pageWorkspace }) => {
    await pageWorkspace.open();
    const docEditor = await pageWorkspace.createBasicDocument();
    const chooserRequest = await docEditor.openDropboxPicker();
    const options = new URL(chooserRequest.url()).searchParams;
    expect(options.get("app_key")).toBeTruthy();
    expect(options.get("link_type")).toBe("preview");
  });
});
