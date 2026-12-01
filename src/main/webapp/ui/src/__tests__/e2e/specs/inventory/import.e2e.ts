import type { Page } from "@playwright/test";
import { expect } from "@playwright/test";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import type { InventoryPage } from "@/__tests__/e2e/pageObjects/inventory/InventoryPage";
import { tags } from "@/__tests__/e2e/tags";
import { fixturePath, uniqueName } from "@/__tests__/e2e/testData";

const CONTAINERS_CSV = fixturePath(import.meta.url, "fixtures/containers_import_all_columns.csv");
const SAMPLES_CSV = fixturePath(import.meta.url, "fixtures/samples_import_with_id.csv");
const SUBSAMPLES_CSV = fixturePath(import.meta.url, "fixtures/subsamples_import_all_columns.csv");
const INSTRUMENTS_CSV = fixturePath(import.meta.url, "fixtures/instruments_import_all_columns.csv");
const MULTISELECT_SAMPLES_CSV = fixturePath(import.meta.url, "fixtures/samples_import_multiselect.csv");

async function expectContainerImportedToBench(page: Page, pageInventory: InventoryPage): Promise<void> {
  await page.goto("/inventory/search?resultType=CONTAINER");
  await pageInventory.isLoaded();
  await pageInventory.searchPanel.search("Container1");
  await pageInventory.searchPanel.open("Container1");
  const breadcrumb = pageInventory.detailsPanel.section("Overview").getByRole("navigation", { name: "breadcrumb" });
  await expect(breadcrumb).toContainText("My Bench");
  await expect(breadcrumb).toContainText("imported items");
}

test.describe(`Inventory CSV Import`, { tag: [tags.INVENTORY, tags.MOBILE] }, () => {
  test(`As a user, I can import one CSV file after disabling global ID mapping`, async ({ pageInventory, page }) => {
    await pageInventory.open();
    await pageInventory.isLoaded();

    const importPage = await pageInventory.openCsvImport("CONTAINERS");
    await importPage.uploadCsv(CONTAINERS_CSV);
    await importPage.setColumnChecked("Parent container global ID", false);
    await importPage.clickImport();

    await expectContainerImportedToBench(page, pageInventory);
  });

  test(`As a user, I can import two CSV files connected by Import ID after disabling global ID mappings`, async ({
    pageInventory,
    page,
  }) => {
    await pageInventory.open();
    await pageInventory.isLoaded();

    const importPage = await pageInventory.openCsvImport("CONTAINERS");
    await importPage.uploadCsv(CONTAINERS_CSV);
    await importPage.setColumnChecked("Parent container global ID", false);

    await importPage.selectTab("SAMPLES");
    await importPage.uploadCsv(SAMPLES_CSV);
    await importPage.setColumnChecked("Parent Container Global ID", false);
    await importPage.clickImport();

    await expectContainerImportedToBench(page, pageInventory);

    await page.goto("/inventory/search?resultType=SAMPLE");
    await pageInventory.isLoaded();
    await pageInventory.searchPanel.search("BA 1");
    await expect(pageInventory.searchPanel.row("BA 1")).toBeVisible();
  });

  test(`As a user, I can import three CSV files connected by Import ID after disabling global ID mappings`, async ({
    pageInventory,
    page,
  }) => {
    await pageInventory.open();
    await pageInventory.isLoaded();

    const importPage = await pageInventory.openCsvImport("CONTAINERS");
    await importPage.uploadCsv(CONTAINERS_CSV);
    await importPage.setColumnChecked("Parent container global ID", false);

    await importPage.selectTab("SAMPLES");
    await importPage.uploadCsv(SAMPLES_CSV);
    await importPage.setColumnChecked("Parent Container Global ID", false);

    await importPage.selectTab("SUBSAMPLES");
    await importPage.uploadCsv(SUBSAMPLES_CSV);
    await importPage.setColumnChecked("Parent sample global ID", false);
    await importPage.clickImport();

    await expectContainerImportedToBench(page, pageInventory);

    await page.goto("/inventory/search?resultType=SAMPLE");
    await pageInventory.isLoaded();
    await pageInventory.searchPanel.search("BA 1");
    await expect(pageInventory.searchPanel.row("BA 1")).toBeVisible();

    await page.goto("/inventory/search?resultType=SUBSAMPLE");
    await pageInventory.isLoaded();
    await pageInventory.searchPanel.search("Subsample1");
    await expect(pageInventory.searchPanel.row("Subsample1")).toBeVisible();
  });

  test(`As a user, I can see Import disabled when both Import ID and Parent container global ID are unmapped`, async ({
    pageInventory,
  }) => {
    await pageInventory.open();
    await pageInventory.isLoaded();
    const importPage = await pageInventory.openCsvImport("CONTAINERS");
    await importPage.uploadCsv(CONTAINERS_CSV);

    await importPage.setColumnChecked("Parent container global ID", false);
    await importPage.setColumnChecked("Import ID", false);

    await expect(importPage.blockedWarning).toContainText("csv documents cannot be imported");
    await expect(importPage.importButton).toBeDisabled();

    await importPage.setColumnChecked("Import ID", true);
    await expect(importPage.importButton).toBeEnabled();
  });

  test(`As a user, I can go to the Instruments tab and import an instruments CSV file creating a new template`, async ({
    pageInventory,
    page,
  }) => {
    await pageInventory.open();
    await pageInventory.isLoaded();

    const importPage = await pageInventory.openCsvImport("INSTRUMENTS");

    await expect(importPage.main.getByRole("radio", { name: "Create new template." })).toBeVisible();
    await expect(importPage.main.getByRole("radio", { name: "Choose existing template." })).toBeVisible();
    await expect(importPage.importButton).toBeDisabled();

    await importPage.uploadCsv(INSTRUMENTS_CSV);
    await expect(importPage.importButton).toBeEnabled();

    await importPage.chooseExistingTemplate();
    await expect(importPage.importButton).toBeDisabled();

    await importPage.chooseNewTemplate();
    await expect(importPage.importButton).toBeEnabled();

    await importPage.setColumnChecked("Parent Container (Global ID)", false);
    await importPage.clickImport();

    await page.goto("/inventory/search?resultType=INSTRUMENT");
    await pageInventory.isLoaded();
    await pageInventory.searchPanel.search("Instrument01");
    await expect(pageInventory.searchPanel.row("Instrument01")).toBeVisible();
  });

  test(`As a user, I can import multi-select cells into an existing template's choice field`, async ({
    clientInventory,
    pageInventory,
  }) => {
    const templateName = uniqueName("e2e-import-template");
    await clientInventory.createSampleTemplate({
      name: templateName,
      fields: [
        { name: "Colour", type: "string" },
        { name: "Disciplines", type: "choice", definition: { options: ["Bio", "Chem", "Phys"] } },
        { name: "Batch", type: "string" },
      ],
    });
    await pageInventory.open();
    await pageInventory.isLoaded();

    const importPage = await pageInventory.openCsvImport("SAMPLES");
    await importPage.uploadCsv(MULTISELECT_SAMPLES_CSV);
    await importPage.selectExistingTemplate(templateName);
    await importPage.clickImport();

    for (const { name, colour, disciplines, batch } of [
      { name: "Multiselect Export Format", colour: "Red", disciplines: ["Bio", "Chem"], batch: "B-001" },
      { name: "Multiselect Comma List", colour: "Blue", disciplines: ["Chem", "Phys"], batch: "B-002" },
    ]) {
      const { records } = await clientInventory.searchByName(name, "SAMPLE");
      const imported = records.find((record) => record.name === name);
      if (!imported) throw new Error(`Sample "${name}" was not imported.`);
      const { fields } = await clientInventory.getSample(imported.id);
      expect(fields?.map((f) => [f.name, f.type === "choice" ? f.selectedOptions : f.content])).toEqual([
        ["Colour", colour],
        ["Disciplines", disciplines],
        ["Batch", batch],
      ]);
    }
  });
});
