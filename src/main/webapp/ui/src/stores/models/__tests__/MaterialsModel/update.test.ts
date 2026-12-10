import { HttpResponse, http } from "msw";
import { expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { ListOfMaterials } from "../../MaterialsModel";
import { makeMockSubSample } from "../SubSampleModel/mocking";
import { makeMockMaterial } from "./mocking";

const trackEvent = vi.fn();

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({
    authStore: { isSynchronizing: false },
    materialsStore: { canEdit: true },
    uiStore: { addAlert: () => {} },
    trackingStore: { trackEvent },
    unitStore: { getUnit: () => ({ label: "ml" }) },
  }),
}));

test("saving a list that changes inventory quantities tracks the quantities update", async () => {
  server.use(http.put("*/api/inventory/v1/listOfMaterials/1", () => HttpResponse.json({})));
  const list = new ListOfMaterials({ id: 1, name: "List", description: "", elnFieldId: 2, materials: [] });
  const material = makeMockMaterial({ invRec: makeMockSubSample() });
  material.selected = true;
  material.updateInventoryQuantity = true;
  material.usedQuantityDelta = 100;
  list.materials = [material];

  await list.update();

  expect(trackEvent).toHaveBeenCalledWith("user:update_quantities:list_of_materials:document_editor", {
    id: 1,
    elnFieldId: 2,
  });
});
