import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { observable } from "mobx";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import createAccentedTheme from "../../../accentedTheme";
import { ACCENT_COLOR as INVENTORY_COLOR } from "../../../assets/branding/rspace/inventory";
import InvApiService from "../../../common/InvApiService";
import { IsValid } from "../../../components/ValidatingSubmitButton";
import { ListOfMaterials } from "../../../stores/models/MaterialsModel";
import { makeMockRootStore } from "../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../stores/stores-context";
import MaterialsDialog from "../MaterialsDialog";

vi.mock("../../../common/InvApiService", () => ({
  default: {
    get: () => Promise.resolve({ data: {} }),
    query: () => Promise.resolve({ data: { totalHits: 0, subSamples: [] } }),
  },
}));
vi.mock("../../../stores/stores/getRootStore", () => ({
  default: () => ({
    materialsStore: { canEdit: true },
    peopleStore: { currentUser: null },
    uiStore: { addAlert: () => {} },
    searchStore: { savedSearches: [], savedBaskets: [], getBaskets: () => Promise.resolve() },
    trackingStore: { trackEvent: () => {} },
  }),
}));

function subSampleSearches(query: { mock: { calls: Array<Array<unknown>> } }) {
  return query.mock.calls.filter(([endpoint]) => endpoint === "subSamples").length;
}

describe("MaterialsDialog", () => {
  beforeEach(() => {
    server.use(
      http.get("*/analyticsProperties", () => HttpResponse.json({ analyticsEnabled: false })),
      http.get("*/deploymentproperties/ajax/property", () => HttpResponse.json(false)),
    );
  });

  test("Mounting open with a list does not search; opening the picker searches once", async () => {
    const user = userEvent.setup();
    const query = vi.spyOn(InvApiService, "query");
    const list = new ListOfMaterials({
      id: 1,
      name: "List 1",
      description: "Description",
      elnFieldId: 5,
      materials: [],
    });
    const rootStore = makeMockRootStore({
      searchStore: { savedSearches: [], savedBaskets: [], getBaskets: () => Promise.resolve() },
      peopleStore: { currentUser: null },
      materialsStore: observable({
        canEdit: true,
        currentList: list,
        originalList: list,
        isListNew: false,
        isListExisting: true,
        isListValid: true,
        isCurrentListUnchanged: true,
        cantSaveCurrentList: IsValid(),
        getFieldMaterialsListings: () => Promise.resolve(),
        setCurrentList: () => {},
      }),
    });

    render(
      <storesContext.Provider value={rootStore}>
        <ThemeProvider theme={createAccentedTheme(INVENTORY_COLOR)}>
          <MaterialsDialog open={true} setOpen={() => {}} />
        </ThemeProvider>
      </storesContext.Provider>,
    );

    const addItems = await screen.findByRole("button", { name: "inventory:materialsListing.actions.addItems" });
    expect(subSampleSearches(query)).toBe(0);

    await user.click(addItems);
    await vi.waitFor(() => expect(subSampleSearches(query)).toBe(1));
  });
});
