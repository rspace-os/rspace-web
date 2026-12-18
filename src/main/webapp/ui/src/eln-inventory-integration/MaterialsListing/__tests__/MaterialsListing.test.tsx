import { render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { server } from "@/__tests__/mswServer";
import { makeMockRootStore } from "@/stores/stores/__tests__/RootStore/mocking";
import MaterialsStore from "@/stores/stores/MaterialsStore";
import type { RootStore } from "@/stores/stores/RootStore";
import { storesContext } from "@/stores/stores-context";
import { MaterialsListing } from "../MaterialsListing";

// ListOfMaterials reads canEdit from the singleton; a boolean skips its own canEdit request.
vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({ authStore: { isSynchronizing: false }, materialsStore: { canEdit: true } }),
}));

function makeStores() {
  const resolved = () => Promise.resolve();
  const addAlert = vi.fn();
  const rootStore = makeMockRootStore({
    authStore: { synchronizeWithSessionStorage: resolved },
    peopleStore: { fetchCurrentUser: resolved },
    unitStore: { fetchUnits: resolved },
    uiStore: { addAlert },
  });
  rootStore.materialsStore = new MaterialsStore(rootStore as unknown as RootStore);
  return { rootStore, addAlert };
}

describe("MaterialsListing", () => {
  test("loads the lists of every field in a document with one request", async () => {
    let documentRequests = 0;
    let fieldRequests = 0;
    server.use(
      // MaterialsDialog's Analytics provider
      http.get("/session/ajax/analyticsProperties", () => HttpResponse.json({ analyticsEnabled: false })),
      http.get("/api/inventory/v1/listOfMaterials/forDocument/5", () => {
        documentRequests++;
        return HttpResponse.json([{ id: 1, name: "List 1", description: "", elnFieldId: 11, materials: [] }]);
      }),
      http.get("/api/inventory/v1/listOfMaterials/forField/:fieldId", () => {
        fieldRequests++;
        return HttpResponse.json([]);
      }),
    );

    render(
      <storesContext.Provider value={makeStores().rootStore}>
        <MaterialsListing elnFieldId="11" documentId="5" canEdit={true} fabRightPadding={0} />
        <MaterialsListing elnFieldId="12" documentId="5" canEdit={true} fabRightPadding={0} />
      </storesContext.Provider>,
    );

    // getByRole semantics: exactly one field (11) shows the launcher; field 12 has no lists.
    expect(
      await screen.findByRole("button", { name: "inventory:materialsListing.launcher.showAssociatedLists" }),
    ).toBeInTheDocument();
    expect(documentRequests).toBe(1);
    expect(fieldRequests).toBe(0);
  });

  // An unhandled rejection from either effect fails the test run.
  test("handles a failed shared request in every field, with one alert and one log", async () => {
    const consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
    server.use(
      http.get("/api/inventory/v1/listOfMaterials/forDocument/5", () => new HttpResponse(null, { status: 500 })),
    );
    const { rootStore, addAlert } = makeStores();

    render(
      <storesContext.Provider value={rootStore}>
        <MaterialsListing elnFieldId="11" documentId="5" canEdit={true} fabRightPadding={0} />
        <MaterialsListing elnFieldId="12" documentId="5" canEdit={true} fabRightPadding={0} />
      </storesContext.Provider>,
    );

    await waitFor(() => expect(addAlert).toHaveBeenCalledTimes(1));
    expect(consoleError).toHaveBeenCalledTimes(1);
    expect(consoleError.mock.calls[0][0]).toMatch(/^Error fetching Lists of Materials/);
    consoleError.mockRestore();
  });

  test("handles a failed per-field request when the document id is missing", async () => {
    const consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
    server.use(
      http.get("/api/inventory/v1/listOfMaterials/forField/11", () => new HttpResponse(null, { status: 500 })),
    );
    const { rootStore, addAlert } = makeStores();

    render(
      <storesContext.Provider value={rootStore}>
        <MaterialsListing elnFieldId="11" canEdit={true} fabRightPadding={0} />
      </storesContext.Provider>,
    );

    await waitFor(() => expect(addAlert).toHaveBeenCalledTimes(1));
    expect(consoleError).toHaveBeenCalledTimes(1);
    expect(consoleError.mock.calls[0][0]).toMatch(/^Error fetching Lists of Materials/);
    consoleError.mockRestore();
  });
});
