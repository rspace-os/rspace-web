import "@/stores/stores/RootStore";
import { expect, test } from "vitest";
import { ListOfMaterials } from "../../../models/MaterialsModel";
import getRootStore from "../../getRootStore";

const makeList = (id: number) =>
  new ListOfMaterials({ id, name: `List ${id}`, description: "", elnFieldId: 7, materials: [] });

test("setting a list the field does not list yet adds it, keeping the field's other lists", () => {
  const { materialsStore } = getRootStore();
  materialsStore.canEdit = true;
  materialsStore.fieldLists.set(7, [makeList(101), makeList(102)]);

  materialsStore.setCurrentList(makeList(103));

  expect(materialsStore.fieldLists.get(7)?.map((list) => list.id)).toEqual([101, 102, 103]);
});
