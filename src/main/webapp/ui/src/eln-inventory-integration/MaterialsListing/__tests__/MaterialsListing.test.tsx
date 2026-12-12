import "@/__tests__/__mocks__/matchMedia";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { observable } from "mobx";
import type React from "react";
import { describe, expect, test, vi } from "vitest";

// Plain counters: Vitest resets mock functions before each test, which would hide an eager import.
const dialogModule: { evaluations: number; renders: number; listFieldId: number | null } = {
  evaluations: 0,
  renders: 0,
  listFieldId: null,
};

function mockDialogModule(loaded: Promise<void>) {
  vi.doMock("../MaterialsDialog", async () => {
    dialogModule.evaluations += 1;
    await loaded;
    return {
      default: ({ open, setOpen }: { open: boolean; setOpen: (value: boolean) => void }) => {
        dialogModule.renders += 1;
        return open ? (
          <div role="dialog" aria-label="List of Materials">
            {`Field ${dialogModule.listFieldId}`}
            <button type="button" aria-label="Close" onClick={() => setOpen(false)} />
          </div>
        ) : null;
      },
    };
  });
}

vi.mock("../../../common/InvApiService", () => ({ default: { get: () => Promise.resolve({ data: true }) } }));

const FIELD_ID = 5;

/*
 * Each test imports a fresh module graph with a fresh dialog mock (vi.resetModules keeps cached mock factories), so
 * the dialog module counts from zero whatever ran before.
 */
async function setup({
  failFieldFetch = false,
  dialogLoaded = Promise.resolve(),
}: {
  failFieldFetch?: boolean;
  dialogLoaded?: Promise<void>;
} = {}) {
  vi.resetModules();
  mockDialogModule(dialogLoaded);
  dialogModule.evaluations = 0;
  dialogModule.renders = 0;
  dialogModule.listFieldId = null;
  // The fresh graph re-initialises the shared i18next instance, so restore the setup file's identifier mode once that
  // init has switched to English; switching earlier loses the race and the test renders English text.
  const { default: i18n } = await import("@/modules/common/i18n");
  if (i18n.isInitializing) await new Promise((resolve) => i18n.on("initialized", resolve));
  await i18n.loadNamespaces("common");
  i18n.options.appendNamespaceToCIMode = true;
  await i18n.changeLanguage("cimode");
  const [
    { MaterialsListing, NewMaterialsListing },
    { ListOfMaterials },
    { makeMockRootStore },
    { storesContext },
    { mkAlert },
  ] = await Promise.all([
    import("../MaterialsListing"),
    import("../../../stores/models/MaterialsModel"),
    import("../../../stores/stores/__tests__/RootStore/mocking"),
    import("../../../stores/stores-context"),
    import("../../../stores/contexts/Alert"),
  ]);

  const list = new ListOfMaterials({
    id: 1,
    name: "List 1",
    description: "Description",
    elnFieldId: FIELD_ID,
    materials: [],
  });
  const uiStore = { addAlert: (_alert: unknown) => {}, removeAlert: (_alert: unknown) => {} };
  const rootStore = makeMockRootStore({
    uiStore,
    materialsStore: observable({
      canEdit: true,
      fieldLists: new Map(failFieldFetch ? [] : [[FIELD_ID, [list]]]),
      setup: () => Promise.resolve(),
      getFieldMaterialsListings: () => {
        if (failFieldFetch) {
          uiStore.addAlert(mkAlert({ title: "Could not fetch the lists", message: "Server error", variant: "error" }));
        }
        return Promise.resolve();
      },
      setCurrentList: () => {},
      newListOfMaterials: (fieldId: number) => {
        dialogModule.listFieldId = fieldId;
      },
    }),
  });
  const renderWithStores = (ui: React.ReactElement) =>
    render(<storesContext.Provider value={rootStore}>{ui}</storesContext.Provider>);
  return { MaterialsListing, NewMaterialsListing, renderWithStores };
}

describe("MaterialsListing", () => {
  test("A closed listing does not request the dialog module until its opener is hovered", async () => {
    const user = userEvent.setup();
    const { MaterialsListing, renderWithStores } = await setup();
    renderWithStores(<MaterialsListing elnFieldId={String(FIELD_ID)} canEdit={true} fabRightPadding={0} />);

    const opener = await screen.findByRole("button", {
      name: "inventory:materialsListing.launcher.showAssociatedLists",
    });
    expect(dialogModule.evaluations).toBe(0);

    await user.hover(opener);
    await vi.waitFor(() => expect(dialogModule.evaluations).toBe(1));
    expect(dialogModule.renders).toBe(0);
  });

  test("Focusing the opener prefetches the dialog module", async () => {
    const user = userEvent.setup();
    const { MaterialsListing, renderWithStores } = await setup();
    renderWithStores(<MaterialsListing elnFieldId={String(FIELD_ID)} canEdit={true} fabRightPadding={0} />);

    const opener = await screen.findByRole("button", {
      name: "inventory:materialsListing.launcher.showAssociatedLists",
    });
    expect(dialogModule.evaluations).toBe(0);

    await user.tab();
    expect(opener).toHaveFocus();
    await vi.waitFor(() => expect(dialogModule.evaluations).toBe(1));
  });

  test("Choosing a list opens the dialog", async () => {
    const user = userEvent.setup();
    const { MaterialsListing, renderWithStores } = await setup();
    renderWithStores(<MaterialsListing elnFieldId={String(FIELD_ID)} canEdit={true} fabRightPadding={0} />);

    await user.click(
      await screen.findByRole("button", {
        name: "inventory:materialsListing.launcher.showAssociatedLists",
      }),
    );
    await user.click(await screen.findByRole("menuitem", { name: /List 1/ }));

    expect(await screen.findByRole("dialog", { name: "List of Materials" })).toBeInTheDocument();
  });

  test("A failed fetch of the field's lists shows an alert without loading the dialog", async () => {
    const { MaterialsListing, renderWithStores } = await setup({ failFieldFetch: true });
    renderWithStores(<MaterialsListing elnFieldId={String(FIELD_ID)} canEdit={true} fabRightPadding={0} />);

    expect(await screen.findByText("Could not fetch the lists")).toBeInTheDocument();
    expect(dialogModule.evaluations).toBe(0);
  });
});

describe("NewMaterialsListing", () => {
  test("The dialog is rendered only after the first open and can be closed", async () => {
    const user = userEvent.setup();
    const { NewMaterialsListing, renderWithStores } = await setup();
    renderWithStores(<NewMaterialsListing elnFieldId={String(FIELD_ID)} />);
    expect(dialogModule.renders).toBe(0);

    await user.click(screen.getByRole("button", { name: "inventory:materialsListing.launcher.newList" }));
    const dialog = await screen.findByRole("dialog", { name: "List of Materials" });

    await user.click(screen.getByRole("button", { name: "Close" }));
    expect(dialog).not.toBeInTheDocument();
  });

  test("While the dialog first loads, other fields cannot open it on their own list", async () => {
    const user = userEvent.setup();
    let finishLoading = () => {};
    const dialogLoaded = new Promise<void>((resolve) => {
      finishLoading = resolve;
    });
    const { NewMaterialsListing, renderWithStores } = await setup({ dialogLoaded });
    renderWithStores(
      <>
        <NewMaterialsListing elnFieldId={String(FIELD_ID)} />
        <NewMaterialsListing elnFieldId={String(FIELD_ID + 1)} />
      </>,
    );
    const [firstOpener] = screen.getAllByRole("button", { name: "inventory:materialsListing.launcher.newList" });

    await user.click(firstOpener);
    const loading = await screen.findByRole("dialog", { name: "inventory:materialsListing.launcher.loadingDialog" });
    await vi.waitFor(() => expect(loading).toContainElement(document.activeElement as HTMLElement));
    expect(
      screen.queryByRole("button", { name: "inventory:materialsListing.launcher.newList" }),
    ).not.toBeInTheDocument();

    finishLoading();
    const dialog = await screen.findByRole("dialog", { name: "List of Materials" });
    expect(screen.getAllByRole("dialog")).toEqual([dialog]);
    expect(within(dialog).getByText(`Field ${FIELD_ID}`)).toBeInTheDocument();
  });
});
