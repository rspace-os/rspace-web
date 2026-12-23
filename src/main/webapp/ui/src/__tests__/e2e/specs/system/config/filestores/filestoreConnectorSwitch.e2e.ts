// Developed with funding from the Digital Research Alliance of Canada
import { statSync } from "node:fs";
import { expect } from "@playwright/test";
import { env } from "@/__tests__/e2e/env";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { tags } from "@/__tests__/e2e/tags";

test.describe("iRODS connector change", { tag: tags.SYSTEM }, () => {
  test.use({ filestoreBackend: "irods" });
  test.skip(
    env.integrationMode !== "mock" || !env.irodsHttpFilestoreUrl,
    "Needs the mock iRODS zone with its HTTP API; see the e2e README.",
  );

  test("As a user, my filestore and my document links keep working after the sysadmin changes the file system's connector, in both directions", async ({
    flowFilestore,
    pageGallery,
    pageWorkspace,
  }) => {
    // two connector changes, each through the sysadmin config page, plus legacy logins and downloads
    test.slow();
    const { seededFolderPath, dataset, linkedFolderPath, credentials, createFilestore } = flowFilestore;
    const { sampleFile, sampleFolders, entries } = dataset;
    if (!credentials) {
      throw new Error("The mock iRODS backend always has a login.");
    }
    // made while the file system uses Jargon
    const filestore = await createFilestore(seededFolderPath);
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const picker = await editor.openGalleryPicker();
    await picker.goToSection("Filestores");
    await picker.openFolder(filestore.name, credentials);
    await picker.selectFilestoreItems([sampleFile, ...sampleFolders]);
    await picker.add();
    const document = await editor.saveAndView();
    // the address bar of a new basic document reopens it in edit mode, so reopen it by id
    const documentId = document.getId();
    // a login on the older pages too, so this web session holds a Jargon client before the change
    await document.downloadFilestoreLink(sampleFile, { loginWith: credentials });

    for (const connector of ["irods-http", "irods"] as const) {
      await flowFilestore.switchIrodsConnector(connector);

      // the Gallery asks for the iRODS login again, then lists the same folder
      await pageGallery.openFilestoresSection();
      await pageGallery.openFilestore(filestore.name, credentials);
      for (const entry of entries) {
        await expect(pageGallery.fileCell(entry)).toBeVisible();
      }

      // the links made before the change open, and show the address of the connector now in use
      const reopened = await pageWorkspace.openDocument(documentId);
      const linked = [
        { name: sampleFile, originalPath: `${seededFolderPath}/${sampleFile}` },
        ...sampleFolders.map((folder) => ({ name: folder, originalPath: linkedFolderPath(folder) })),
      ];
      for (const { name, originalPath } of linked) {
        const details = await reopened.openFilestoreLink(name);
        await expect(details.detail("Original path:")).toHaveText(originalPath);
        await expect(details.detail("URL:")).toHaveText(flowFilestore.fileSystemUrl(connector));
        await details.close();
      }
      // the older pages ask for the login again too: the session's client was built for the other connector
      const download = await reopened.downloadFilestoreLink(sampleFile, { loginWith: credentials });
      expect(await download.failure()).toBeNull();
      expect(statSync(await download.path()).size).toBeGreaterThan(0);
    }
  });
});
