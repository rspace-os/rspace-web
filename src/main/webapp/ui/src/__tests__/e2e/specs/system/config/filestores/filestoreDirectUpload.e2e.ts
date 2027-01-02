import { expect } from "@playwright/test";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { tags } from "@/__tests__/e2e/tags";
import { uniqueName } from "@/__tests__/e2e/testData";

test.describe("s3 filestore direct upload", { tag: tags.SYSTEM }, () => {
  test.use({ filestoreBackend: "s3" });

  test("As a user with write access, I can upload a file from my computer into a folder of an S3 filestore", async ({
    flowFilestore,
    pageGallery,
  }) => {
    const { seededFolderPath, dataset, createFilestore, deleteFromFilestore } = flowFilestore;
    const [folder] = dataset.sampleFolders;
    const filestore = await createFilestore(seededFolderPath);
    const name = `${uniqueName("e2e-direct-upload")}.txt`;

    await pageGallery.openFilestoresSection();
    await pageGallery.openFilestore(filestore.name);
    await pageGallery.openFilestoreFolder(folder);
    let passed = false;
    try {
      await pageGallery.uploadFile({ name, mimeType: "text/plain", buffer: Buffer.from("uploaded") });
      await expect(pageGallery.fileCell(name)).toBeVisible();
      passed = true;
    } finally {
      // The bucket outlives the run, and in real mode it is shared. After a failure the file may
      // not exist, so only a passing test reports a failed cleanup.
      await deleteFromFilestore(filestore, `${folder}/${name}`).catch((e: unknown) => {
        if (passed) throw e;
      });
    }
  });
});
