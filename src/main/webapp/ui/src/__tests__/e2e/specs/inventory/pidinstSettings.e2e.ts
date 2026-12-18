import { expect } from "@playwright/test";
import type { SysadminClient } from "@/__tests__/e2e/api/clients/SysadminClient";
import { env } from "@/__tests__/e2e/env";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { lastB2instConnectionTestAuthorization } from "@/__tests__/e2e/mocks/b2instControl";
import { tags } from "@/__tests__/e2e/tags";
import { uniqueName } from "@/__tests__/e2e/testData";

/** PIDINST settings are global and other specs leave a provider enabled, so tests start from none. */
async function disableAllPidinstProviders(clientSysadmin: SysadminClient): Promise<void> {
  await clientSysadmin.disablePidinstProvider("PIDINST_DATACITE");
  await clientSysadmin.disablePidinstProvider("PIDINST_B2INST");
}

test.describe(`Inventory PIDINST Settings UI`, { tag: [tags.INVENTORY, tags.MOBILE] }, () => {
  test(`As a sysadmin, I can enable PIDINST via DataCite or B2INST, but not both at once`, async ({
    clientSysadmin,
    flowSysadminInventory,
  }) => {
    env.assertGlobalMutationsAllowed("PIDINST Settings UI provider switch");
    await disableAllPidinstProviders(clientSysadmin);

    let dialog = await flowSysadminInventory.openIdentifierSettings();
    await dialog.openPidinstTab();
    await dialog.selectPidinstProvider("DataCite");
    await dialog.fillPidinstDatacite({
      server: "Test",
      username: "e2e-settings-ui-dummy",
      password: "e2e-settings-ui-dummy",
      repositoryPrefix: "10.99999",
    });
    await dialog.pidinstEnableToggle("DataCite").check();
    await dialog.savePidinst();
    await expect(dialog.pidinstEnableToggle("DataCite")).toBeChecked();
    await dialog.close();

    dialog = await flowSysadminInventory.openIdentifierSettings();
    await dialog.openPidinstTab();
    await expect(dialog.pidinstTab).toContainText("DataCite Connected");

    await dialog.selectPidinstProvider("B2INST");
    await dialog.fillPidinstB2Inst({
      serverUrl: "https://example.com",
      communityId: "e2e-settings-ui-dummy",
      token: "e2e-settings-ui-dummy",
    });
    await dialog.pidinstEnableToggle("B2INST").check();
    await expect(
      dialog.root.getByText("Only one PIDINST provider can be enabled").filter({ visible: true }),
    ).toBeVisible();
    await expect(dialog.root.getByRole("button", { name: "Save", exact: true })).toBeDisabled();

    await dialog.selectPidinstProvider("DataCite");
    await dialog.pidinstEnableToggle("DataCite").uncheck();
    await dialog.savePidinst();

    await dialog.selectPidinstProvider("B2INST");
    await expect(dialog.pidinstEnableToggle("B2INST")).toBeChecked();
    await dialog.savePidinst();
    await expect(dialog.pidinstEnableToggle("B2INST")).toBeChecked();
    await dialog.close();

    dialog = await flowSysadminInventory.openIdentifierSettings();
    await dialog.openPidinstTab();
    await expect(dialog.pidinstTab).toContainText("B2INST Connected");
    await dialog.selectPidinstProvider("DataCite");
    await expect(dialog.pidinstEnableToggle("DataCite")).not.toBeChecked();
    await dialog.close();
  });

  test(`As a sysadmin, my saved B2INST token is never sent back to the browser and survives saving other changes`, async ({
    clientSysadmin,
    flowSysadminInventory,
  }) => {
    test.skip(env.integrationMode === "real", "needs the mock B2INST server to see which token RSpace sends");
    env.assertGlobalMutationsAllowed("PIDINST Settings UI secret masking");
    const token = uniqueName("e2e-b2inst-token");
    await disableAllPidinstProviders(clientSysadmin);

    try {
      let dialog = await flowSysadminInventory.openIdentifierSettings();
      await dialog.openPidinstTab();
      await dialog.selectPidinstProvider("B2INST");
      await dialog.fillPidinstB2Inst({ serverUrl: env.mockBackendBaseUrl, communityId: "e2e-masking", token });
      await dialog.pidinstEnableToggle("B2INST").check();
      await dialog.savePidinst();
      await dialog.close();

      const reopened = await flowSysadminInventory.openIdentifierSettingsWithPayload();
      expect(reopened.payload).toContain("e2e-masking");
      expect(reopened.payload).not.toContain(token);
      dialog = reopened.dialog;
      await dialog.openPidinstTab();
      await dialog.selectPidinstProvider("B2INST");
      await expect(dialog.b2instTokenField()).toHaveValue("");
      await expect(dialog.b2instTokenField()).toHaveAttribute("placeholder", "(unchanged)");

      await dialog.fillPidinstB2Inst({ communityId: "e2e-masking-renamed" });
      await dialog.savePidinst();
      await expect(await dialog.testSavedConnection()).toHaveText("Connection succeeded");
      expect(await lastB2instConnectionTestAuthorization()).toBe(`Bearer ${token}`);
    } finally {
      // Don't leave B2INST pointing at the mock server for later specs.
      await clientSysadmin.disablePidinstProvider("PIDINST_B2INST");
    }
  });

  test(`As a user, the Create PIDINST button is disabled when no provider is configured`, async ({
    clientSysadmin,
    pageInventory,
    clientInventory,
    page,
  }) => {
    env.assertGlobalMutationsAllowed("PIDINST Settings UI disable all providers");

    await disableAllPidinstProviders(clientSysadmin);

    const instrumentName = uniqueName("e2e-pidinst-disabled-instrument");
    await clientInventory.createInstrument({ name: instrumentName });

    await page.goto(`/inventory/search?resultType=INSTRUMENT`);
    await pageInventory.searchPanel.search(instrumentName);
    await pageInventory.searchPanel.open(instrumentName);
    await pageInventory.detailsPanel.expandSection("Identifiers");

    await expect(pageInventory.detailsPanel.identifierCreateButton("PIDINST")).toBeDisabled();
  });
});
