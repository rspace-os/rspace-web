import "@/__tests__/__mocks__/matchMedia";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { observable } from "mobx";
import type React from "react";
import { describe, expect, test, vi } from "vitest";
import { ListOfMaterials } from "../../../stores/models/MaterialsModel";
import { makeMockRootStore } from "../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../stores/stores-context";
import { MaterialsListing, NewMaterialsListing } from "../MaterialsListing";

// Plain counters: Vitest resets mock functions before each test, which would hide an eager import.
const dialogModule = vi.hoisted(() => ({ evaluations: 0, renders: 0 }));

vi.mock("../MaterialsDialog", () => {
  dialogModule.evaluations += 1;
  return {
    default: ({ open, setOpen }: { open: boolean; setOpen: (value: boolean) => void }) => {
      dialogModule.renders += 1;
      return open ? (
        <div role="dialog" aria-label="List of Materials">
          <button type="button" aria-label="Close" onClick={() => setOpen(false)} />
        </div>
      ) : null;
    },
  };
});
vi.mock("../../../common/InvApiService", () => ({ default: { get: () => Promise.resolve({ data: true }) } }));

const FIELD_ID = 5;

function makeRootStore() {
  const list = new ListOfMaterials({
    id: 1,
    name: "List 1",
    description: "Description",
    elnFieldId: FIELD_ID,
    materials: [],
  });
  return makeMockRootStore({
    materialsStore: observable({
      canEdit: true,
      fieldLists: new Map([[FIELD_ID, [list]]]),
      setup: () => Promise.resolve(),
      getFieldMaterialsListings: () => Promise.resolve(),
      setCurrentList: vi.fn(),
      newListOfMaterials: vi.fn(),
    }),
  });
}

function renderWithStores(ui: React.ReactElement) {
  return render(<storesContext.Provider value={makeRootStore()}>{ui}</storesContext.Provider>);
}

describe("MaterialsListing", () => {
  // Runs first: the mocked dialog module is evaluated at most once per file.
  test("A closed listing does not request the dialog module until its opener is hovered", async () => {
    const user = userEvent.setup();
    renderWithStores(<MaterialsListing elnFieldId={String(FIELD_ID)} canEdit={true} fabRightPadding={0} />);

    const opener = await screen.findByRole("button", {
      name: "inventory:materialsListing.launcher.showAssociatedLists",
    });
    expect(dialogModule.evaluations).toBe(0);

    await user.hover(opener);
    await vi.waitFor(() => expect(dialogModule.evaluations).toBe(1));
    expect(dialogModule.renders).toBe(0);
  });

  test("Choosing a list opens the dialog", async () => {
    const user = userEvent.setup();
    renderWithStores(<MaterialsListing elnFieldId={String(FIELD_ID)} canEdit={true} fabRightPadding={0} />);

    await user.click(
      await screen.findByRole("button", {
        name: "inventory:materialsListing.launcher.showAssociatedLists",
      }),
    );
    await user.click(await screen.findByRole("menuitem", { name: /List 1/ }));

    expect(await screen.findByRole("dialog", { name: "List of Materials" })).toBeInTheDocument();
  });
});

describe("NewMaterialsListing", () => {
  test("The dialog is rendered only after the first open and can be closed", async () => {
    const user = userEvent.setup();
    const rendersBefore = dialogModule.renders;
    renderWithStores(<NewMaterialsListing elnFieldId={String(FIELD_ID)} />);
    expect(dialogModule.renders).toBe(rendersBefore);

    await user.click(screen.getByRole("button", { name: "inventory:materialsListing.launcher.newList" }));
    const dialog = await screen.findByRole("dialog", { name: "List of Materials" });

    await user.click(screen.getByRole("button", { name: "Close" }));
    expect(dialog).not.toBeInTheDocument();
  });
});
