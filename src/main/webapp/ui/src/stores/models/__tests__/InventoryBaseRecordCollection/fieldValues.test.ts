import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import RsSet from "../../../../util/set";
import { PersistedBarcode } from "../../Barcode";
import InventoryBaseRecordCollection from "../../InventoryBaseRecordCollection";
import { makeMockContainer } from "../ContainerModel/mocking";

vi.mock("../../../../common/InvApiService", () => ({ default: {} }));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({}),
}));
describe("Computed: fieldValues", () => {
  describe("Should support batch editing of barcodes.", () => {
    test("Should return any shared new barcodes.", () => {
      const containers = new RsSet([
        makeMockContainer({
          id: 1,
          globalId: "IC1",
        }),
        makeMockContainer({
          id: 2,
          globalId: "IC2",
        }),
      ]);

      const collection = new InventoryBaseRecordCollection(containers);
      const barcode = new PersistedBarcode({
        data: "foo",
        newBarcodeRequest: true,
        description: "bar",
      });
      containers.forEach((container) => {
        container.setFieldsDirty({
          barcodes: [barcode],
        });
      });
      expect(collection.fieldValues.barcodes).toEqual([barcode]);
    });
    test("Should not return any shared existing barcodes.", () => {
      const containers = new RsSet([
        makeMockContainer({
          id: 1,
          globalId: "IC1",
          barcodes: [
            {
              id: 1,
              created: "2022-07-21T14:00:00",
              createdBy: "user1a",
              data: "foo",
              description: "bar",
              _links: [],
            },
          ],
        }),
        makeMockContainer({
          id: 2,
          globalId: "IC2",
          barcodes: [
            {
              id: 2,
              created: "2022-07-21T14:00:00",
              createdBy: "user1a",
              data: "foo",
              description: "bar",
              _links: [],
            },
          ],
        }),
      ]);

      const collection = new InventoryBaseRecordCollection(containers);
      expect(collection.fieldValues.barcodes).toEqual([]);
    });
  });
  describe("While a record's image is downloading", () => {
    test("the image counts as varying until it arrives.", () => {
      const containers = [makeMockContainer({ id: 1, globalId: "IC1" }), makeMockContainer({ id: 2, globalId: "IC2" })];
      const collection = new InventoryBaseRecordCollection(new RsSet(containers));
      runInAction(() => {
        for (const container of containers) container.image = "blob:shared";
        containers[0].imageLoading = true;
      });

      expect(collection.fieldValues.image).toBeNull();
      expect(collection.fieldValues.newBase64Image).toBeNull();
      expect(collection.noValueLabel.image).toBe("Enable to set image for all items");

      runInAction(() => {
        containers[0].imageLoading = false;
      });

      expect(collection.fieldValues.image).toBe("blob:shared");
      expect(collection.noValueLabel.image).toBeNull();
    });
  });
});
