import "@/stores/stores/RootStore";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { ListOfMaterials } from "../../../models/MaterialsModel";
import MaterialsStore from "../../MaterialsStore";
import type { RootStore } from "../../RootStore";

vi.mock("../../getRootStore", () => ({
  default: () => ({ authStore: { isSynchronizing: false }, materialsStore: { canEdit: true } }),
}));

const attrs = (id: number) => ({ id, name: `List ${id}`, description: "", elnFieldId: 10, materials: [] });

describe("getMaterialsListing", () => {
  beforeEach(() => {
    server.use(
      http.get("*/api/inventory/v1/listOfMaterials/:id", ({ params }) => HttpResponse.json(attrs(Number(params.id)))),
    );
  });

  it("keeps the current list when makeCurrent is false", async () => {
    const store = new MaterialsStore({} as unknown as RootStore);
    const current = new ListOfMaterials(attrs(2));
    store.setCurrentList(current);

    const fetched = await store.getMaterialsListing(1, { makeCurrent: false });

    expect(fetched.id).toBe(1);
    expect(store.currentList).toBe(current);
  });

  it("makes the fetched list current by default", async () => {
    const store = new MaterialsStore({} as unknown as RootStore);
    store.setCurrentList(new ListOfMaterials(attrs(2)));

    const fetched = await store.getMaterialsListing(1);

    expect(store.currentList).toBe(fetched);
  });
});
