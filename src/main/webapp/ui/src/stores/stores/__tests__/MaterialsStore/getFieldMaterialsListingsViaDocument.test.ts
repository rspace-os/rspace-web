import "@/stores/stores/RootStore";
import { afterEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import type { AxiosResponse } from "@/common/axios";
import InvApiService from "../../../../common/InvApiService";
import type { ListOfMaterialsAttrs } from "../../../models/MaterialsModel";
import MaterialsStore from "../../MaterialsStore";
import type { RootStore } from "../../RootStore";
import { makeMockRootStore } from "../RootStore/mocking";

// ListOfMaterials reads canEdit from the singleton; a boolean skips its own canEdit request.
vi.mock("../../getRootStore", () => ({
  default: () => ({ authStore: { isSynchronizing: false }, materialsStore: { canEdit: true } }),
}));

const lom = (id: number, elnFieldId: number, name = `List ${id}`): ListOfMaterialsAttrs => ({
  id,
  name,
  description: "",
  elnFieldId,
  materials: [],
});

const response = (data: Array<ListOfMaterialsAttrs>) => ({ data }) as AxiosResponse;

function makeStore() {
  const addAlert = vi.fn();
  const store = new MaterialsStore(makeMockRootStore({ uiStore: { addAlert } }) as unknown as RootStore);
  return { store, addAlert };
}

function deferred<T>() {
  let resolve: (value: T) => void = () => {};
  let reject: (reason: unknown) => void = () => {};
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

const names = (store: MaterialsStore, fieldId: number) => store.fieldLists.get(fieldId)?.map((l) => l.name);

afterEach(() => {
  vi.restoreAllMocks();
});

describe("getFieldMaterialsListingsViaDocument", () => {
  test("shares one forDocument request across fields", async () => {
    const get = vi.spyOn(InvApiService, "get").mockResolvedValue(response([lom(1, 1)]));
    const { store } = makeStore();

    await Promise.all([1, 2, 3].map((fieldId) => store.getFieldMaterialsListingsViaDocument(5, fieldId)));

    expect(get).toHaveBeenCalledTimes(1);
    expect(get).toHaveBeenCalledWith("listOfMaterials/forDocument", 5);
  });

  test("fills an empty entry for a field without lists", async () => {
    vi.spyOn(InvApiService, "get").mockResolvedValue(response([lom(1, 1)]));
    const { store } = makeStore();

    await Promise.all([1, 2].map((fieldId) => store.getFieldMaterialsListingsViaDocument(5, fieldId)));

    expect(names(store, 1)).toEqual(["List 1"]);
    expect(store.fieldLists.get(2)).toEqual([]);
  });

  test("groups lists by field in response order", async () => {
    vi.spyOn(InvApiService, "get").mockResolvedValue(response([lom(1, 1), lom(3, 3), lom(2, 1)]));
    const { store } = makeStore();

    await Promise.all([1, 3].map((fieldId) => store.getFieldMaterialsListingsViaDocument(5, fieldId)));

    expect(names(store, 1)).toEqual(["List 1", "List 2"]);
    expect(names(store, 3)).toEqual(["List 3"]);
  });

  test("reuses the result for a field that asks after the response", async () => {
    const get = vi.spyOn(InvApiService, "get").mockResolvedValue(response([lom(1, 1), lom(2, 2)]));
    const { store } = makeStore();

    await store.getFieldMaterialsListingsViaDocument(5, 1);
    await store.getFieldMaterialsListingsViaDocument(5, 2);

    expect(get).toHaveBeenCalledTimes(1);
    expect(names(store, 2)).toEqual(["List 2"]);
  });

  test("refetches after invalidation", async () => {
    const get = vi.spyOn(InvApiService, "get").mockResolvedValue(response([]));
    const { store } = makeStore();

    await store.getFieldMaterialsListingsViaDocument(5, 1);
    store.resetDocumentListCache();
    await store.getFieldMaterialsListingsViaDocument(5, 1);

    expect(get).toHaveBeenCalledTimes(2);
  });

  test("does not overwrite a newer field refresh", async () => {
    const documentResponse = deferred<AxiosResponse>();
    vi.spyOn(InvApiService, "get").mockImplementation((resource) =>
      resource === "listOfMaterials/forDocument"
        ? documentResponse.promise
        : Promise.resolve(response([lom(2, 1, "Newer")])),
    );
    const { store } = makeStore();

    const initialLoad = store.getFieldMaterialsListingsViaDocument(5, 1);
    await store.getFieldMaterialsListings(1);
    documentResponse.resolve(response([lom(1, 1, "Older")]));
    await initialLoad;

    expect(names(store, 1)).toEqual(["Newer"]);
  });

  test("ignores a previous view's success that settles after a reset", async () => {
    const previousView = deferred<AxiosResponse>();
    const get = vi
      .spyOn(InvApiService, "get")
      .mockReturnValueOnce(previousView.promise)
      .mockResolvedValueOnce(response([lom(2, 1, "Current")]));
    const { store } = makeStore();

    const previousLoad = store.getFieldMaterialsListingsViaDocument(5, 1);
    store.resetDocumentListCache();
    await store.getFieldMaterialsListingsViaDocument(5, 1);
    previousView.resolve(response([lom(1, 1, "Previous")]));
    await previousLoad;

    expect(names(store, 1)).toEqual(["Current"]);
    await store.getFieldMaterialsListingsViaDocument(5, 2);
    expect(get).toHaveBeenCalledTimes(2);
  });

  test("ignores a previous view's failure that settles after a reset", async () => {
    const restoreConsole = silenceConsole(["error"], ["Error fetching Lists of Materials"]);
    const previousView = deferred<AxiosResponse>();
    const get = vi
      .spyOn(InvApiService, "get")
      .mockReturnValueOnce(previousView.promise)
      .mockResolvedValueOnce(response([lom(2, 1, "Current")]));
    const { store, addAlert } = makeStore();

    const previousLoad = store.getFieldMaterialsListingsViaDocument(5, 1);
    store.resetDocumentListCache();
    await store.getFieldMaterialsListingsViaDocument(5, 1);
    previousView.reject(new Error("boom"));
    await expect(previousLoad).rejects.toThrow("boom");
    restoreConsole();

    expect(addAlert).not.toHaveBeenCalled();
    expect(names(store, 1)).toEqual(["Current"]);
    await store.getFieldMaterialsListingsViaDocument(5, 2);
    expect(get).toHaveBeenCalledTimes(2);
  });

  test("ignores a previous view's field refresh that settles after a reset", async () => {
    const previousRefresh = deferred<AxiosResponse>();
    vi.spyOn(InvApiService, "get").mockImplementation((resource) =>
      resource === "listOfMaterials/forField"
        ? previousRefresh.promise
        : Promise.resolve(response([lom(2, 1, "Current")])),
    );
    const { store } = makeStore();

    const refresh = store.getFieldMaterialsListings(1);
    store.resetDocumentListCache();
    const currentLoad = store.getFieldMaterialsListingsViaDocument(5, 1);
    previousRefresh.resolve(response([lom(1, 1, "Previous")]));
    await refresh;
    await currentLoad;

    expect(names(store, 1)).toEqual(["Current"]);
  });

  test("alerts once when the shared request fails, then retries", async () => {
    const restoreConsole = silenceConsole(["error"], ["Error fetching Lists of Materials"]);
    const get = vi.spyOn(InvApiService, "get").mockRejectedValue(new Error("boom"));
    const { store, addAlert } = makeStore();

    const results = await Promise.allSettled(
      [1, 2, 3].map((fieldId) => store.getFieldMaterialsListingsViaDocument(5, fieldId)),
    );
    restoreConsole();

    expect(results.map((r) => r.status)).toEqual(["rejected", "rejected", "rejected"]);
    expect(addAlert).toHaveBeenCalledTimes(1);

    get.mockResolvedValue(response([]));
    await store.getFieldMaterialsListingsViaDocument(5, 1);
    expect(get).toHaveBeenCalledTimes(2);
  });
});
