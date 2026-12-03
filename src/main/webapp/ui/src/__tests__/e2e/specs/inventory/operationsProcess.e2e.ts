import { expect } from "@playwright/test";
import type { InventoryClient } from "@/__tests__/e2e/api/clients/InventoryClient";
import type { ApiInventorySample } from "@/__tests__/e2e/api/models/inventory";
import type {
  ProcessWizardComponent,
  WizardOperation,
} from "@/__tests__/e2e/components/inventory/ProcessWizardComponent";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";
import type { InventoryPage } from "@/__tests__/e2e/pageObjects/inventory/InventoryPage";
import { tags } from "@/__tests__/e2e/tags";
import { uniqueName } from "@/__tests__/e2e/testData";

// Remembered process values are per account and change where the wizard opens, so every test here
// runs as a fresh dynamic user.

const ML = 3;
const CELSIUS = 8;

async function createOrigin(client: InventoryClient) {
  return client.createSample({
    name: uniqueName("e2e-process"),
    newSampleSubSamplesCount: 1,
    quantity: { numericValue: 10, unitId: ML },
  });
}

async function openWizard(
  pageInventory: InventoryPage,
  origin: { name: string; subSamples: Array<{ name: string }> },
): Promise<ProcessWizardComponent> {
  await pageInventory.openSearch("SUBSAMPLE");
  await pageInventory.searchPanel.search(origin.name);
  await pageInventory.searchPanel.selectItem(origin.subSamples[0].name);
  return pageInventory.searchPanel.batchActions.openProcessWizard();
}

async function createdSample(client: InventoryClient, name: string): Promise<ApiInventorySample> {
  const { records } = await client.searchByName(name, "SAMPLE");
  const match = records.find((record) => record.name === name);
  if (!match) throw new Error(`No sample named "${name}" was created.`);
  return client.getSample(match.id);
}

/** The local calendar date as YYYY-MM-DD; the browser and this runner share the machine's timezone. */
function localDate(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

function extraField(sample: { extraFields?: ApiInventorySample["extraFields"] }, name: string) {
  return sample.extraFields?.find((field) => field.name === name);
}

const creatingOperations: Array<{
  operation: Exclude<WizardOperation, "Aliquot" | "Pool" | "Derive" | "Destroy">;
  details: Record<string, string>;
  linkField: string;
  expectOutput: (sample: ApiInventorySample) => void;
}> = [
  {
    operation: "Cryopreserve",
    details: { "Storage temperature": "-20", Cryomedium: "10% DMSO" },
    linkField: "Frozen from",
    expectOutput: (sample) => {
      expect(sample.storageTempMax).toEqual({ numericValue: -20, unitId: CELSIUS });
      expect(extraField(sample, "Cryomedium")?.content).toBe("10% DMSO");
    },
  },
  {
    operation: "Passage",
    details: {},
    linkField: "Passaged from",
    expectOutput: (sample) => {
      expect(extraField(sample, "Passage number")?.content).toBe("1");
    },
  },
  {
    operation: "Revive",
    details: {},
    linkField: "Revived from",
    expectOutput: (sample) => {
      expect(sample.storageTempMax).toEqual({ numericValue: 4, unitId: CELSIUS });
    },
  },
];

test.describe("Inventory process operations", { tag: tags.INVENTORY }, () => {
  for (const { operation, details, linkField, expectOutput } of creatingOperations) {
    test(`As a user, I can ${operation.toLowerCase()} a subsample into a new sample linked back to it`, async ({
      flowOperationsEnabled: _,
      clientInventory,
      pageInventory,
    }) => {
      const origin = await createOrigin(clientInventory);

      const wizard = await openWizard(pageInventory, origin);
      await wizard.chooseOperation(operation);
      for (const [label, value] of Object.entries(details)) {
        await wizard.fillDetail(label, value);
      }
      await wizard.goToLocation();
      await wizard.next();
      await wizard.expectStep("Confirm");
      await wizard.perform();

      const sample = await createdSample(clientInventory, `${origin.name} ${operation.toLowerCase()}`);
      expect(extraField(sample, linkField)?.link).toEqual(
        expect.objectContaining({ relationType: "IsDerivedFrom", targetGlobalId: origin.subSamples[0].globalId }),
      );
      expectOutput(sample);
    });
  }

  test("As a user, I can destroy a subsample, emptying it and recording its disposal date", async ({
    flowOperationsEnabled: _,
    clientInventory,
    pageInventory,
  }) => {
    const origin = await createOrigin(clientInventory);

    const wizard = await openWizard(pageInventory, origin);
    await wizard.chooseOperation("Destroy");
    const dayBefore = localDate(new Date());
    await wizard.perform();
    const dayAfter = localDate(new Date());

    const destroyed = await clientInventory.getSubSample(origin.subSamples[0].id);
    expect(destroyed.quantity).toEqual({ numericValue: 0, unitId: ML });

    expect([dayBefore, dayAfter]).toContain(extraField(destroyed, "Disposed")?.content);
  });
});
