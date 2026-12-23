import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { observable, runInAction } from "mobx";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, type Mock, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import createAccentedTheme from "../../../accentedTheme";
import { ACCENT_COLOR as INVENTORY_COLOR } from "../../../assets/branding/rspace/inventory";
import { IsValid } from "../../../components/ValidatingSubmitButton";
import { ListOfMaterials } from "../../../stores/models/MaterialsModel";
import { makeMockRootStore } from "../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../stores/stores-context";
import MaterialsDialog from "../MaterialsDialog";

vi.mock("../../../stores/stores/getRootStore", () => ({
  default: () => ({
    authStore: { isSynchronizing: false },
    materialsStore: { canEdit: true },
    peopleStore: { currentUser: null },
    uiStore: { addAlert: () => {} },
    searchStore: { savedSearches: [], savedBaskets: [], getBaskets: () => Promise.resolve() },
    trackingStore: { trackEvent: () => {} },
  }),
}));

const POP_OUT = "inventory:materialsListing.actions.viewInNewTab";
const FIELD_A = 10;
const FIELD_B = 20;

function makeList(id: number, elnFieldId: number) {
  return new ListOfMaterials({ id, name: `List ${id}`, description: "", elnFieldId, materials: [] });
}

function popupWindow(): Window {
  const frame = document.createElement("iframe");
  document.body.appendChild(frame);
  return frame.contentWindow as Window;
}

function post(data: string, source: Window, origin = window.origin) {
  window.dispatchEvent(new MessageEvent("message", { data, origin, source }));
}

function markClosed(popup: Window) {
  Object.defineProperty(popup, "closed", { value: true, configurable: true });
}

describe("MaterialsDialog pop-out", () => {
  // Lists A and C share field A; list B is in field B.
  const listA = makeList(1, FIELD_A);
  const listB = makeList(2, FIELD_B);
  const listC = makeList(3, FIELD_A);
  let popups: Array<Window>;
  let liveMessageHandlers: Set<EventListenerOrEventListenerObject>;
  let getMaterialsListing: ReturnType<typeof vi.fn>;
  let replaceListInField: ReturnType<typeof vi.fn>;
  let setCurrentList: Mock<(list: ListOfMaterials | undefined) => void>;
  let getFieldMaterialsListings: ReturnType<typeof vi.fn>;
  let setOpen: Mock<(open: boolean) => void>;
  let materialsStore: { currentList: ListOfMaterials | undefined };
  let pendingResponse: Promise<ListOfMaterials> | null;

  // Holds the next list response until the returned function is called.
  const deferNextResponse = () => {
    let respond: (list: ListOfMaterials) => void = () => {};
    pendingResponse = new Promise<ListOfMaterials>((resolve) => {
      respond = resolve;
    });
    return (id: number) => respond(makeList(id, FIELD_A));
  };

  const select = (list: ListOfMaterials) => {
    runInAction(() => {
      materialsStore.currentList = list;
    });
  };

  beforeEach(() => {
    server.use(
      http.get("*/analyticsProperties", () => HttpResponse.json({ analyticsEnabled: false })),
      http.get("*/deploymentproperties/ajax/property", () => HttpResponse.json(false)),
      http.get("*/api/inventory/v1/subSamples", () => HttpResponse.json({ totalHits: 0, subSamples: [] })),
    );
    popups = [];
    vi.spyOn(window, "open").mockImplementation(() => {
      const popup = popupWindow();
      popups.push(popup);
      return popup;
    });
    liveMessageHandlers = new Set();
    const add = window.addEventListener.bind(window);
    const remove = window.removeEventListener.bind(window);
    vi.spyOn(window, "addEventListener").mockImplementation((type, listener, options) => {
      if (type === "message" && listener) liveMessageHandlers.add(listener);
      add(type, listener, options);
    });
    vi.spyOn(window, "removeEventListener").mockImplementation((type, listener, options) => {
      if (type === "message" && listener) liveMessageHandlers.delete(listener);
      remove(type, listener, options);
    });
    pendingResponse = null;
    replaceListInField = vi.fn();
    setCurrentList = vi.fn<(list: ListOfMaterials | undefined) => void>((list) => {
      materialsStore.currentList = list;
    });
    // Like the real store: a fresh object each time, made current unless makeCurrent is false.
    getMaterialsListing = vi.fn((id: number, { makeCurrent = true }: { makeCurrent?: boolean } = {}) => {
      const fieldId = [listA, listB, listC].find((l) => l.id === id)?.elnFieldId ?? FIELD_A;
      const response = pendingResponse ?? Promise.resolve(makeList(id, fieldId));
      pendingResponse = null;
      return response.then((list) => {
        if (makeCurrent) setCurrentList(list);
        return list;
      });
    });
    getFieldMaterialsListings = vi.fn(() => Promise.resolve());
    setOpen = vi.fn<(open: boolean) => void>();
    materialsStore = observable({
      canEdit: true,
      currentList: listA as ListOfMaterials | undefined,
      originalList: listA,
      fieldLists: new Map([
        [FIELD_A, [listA, listC]],
        [FIELD_B, [listB]],
      ]),
      isListNew: false,
      isListExisting: true,
      isListValid: true,
      isCurrentListUnchanged: true,
      cantSaveCurrentList: IsValid(),
      getFieldMaterialsListings,
      setCurrentList,
      getMaterialsListing,
      replaceListInField,
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    document.querySelectorAll("iframe").forEach((frame) => {
      frame.remove();
    });
  });

  function renderDialog() {
    const rootStore = makeMockRootStore({
      searchStore: { savedSearches: [], savedBaskets: [], getBaskets: () => Promise.resolve() },
      peopleStore: { currentUser: null },
      materialsStore,
    });
    return render(
      <storesContext.Provider value={rootStore}>
        <ThemeProvider theme={createAccentedTheme(INVENTORY_COLOR)}>
          <MaterialsDialog open={true} setOpen={setOpen} />
        </ThemeProvider>
      </storesContext.Provider>,
    );
  }

  async function popOut(user: ReturnType<typeof userEvent.setup>) {
    await user.click(await screen.findByRole("button", { name: POP_OUT }));
  }

  test("each pop-out reloads once when it closes, and closed pop-outs lose their handler", async () => {
    const user = userEvent.setup();
    renderDialog();
    const before = liveMessageHandlers.size;
    for (let i = 0; i < 5; i++) await popOut(user);

    post("closing", popups[0]);
    await vi.waitFor(() => expect(setCurrentList).toHaveBeenCalledTimes(1));
    post("closing", popups[4]);
    await vi.waitFor(() => expect(setCurrentList).toHaveBeenCalledTimes(2));
    expect(getMaterialsListing).toHaveBeenCalledTimes(2);

    for (const popup of popups.slice(0, 4)) markClosed(popup);
    await popOut(user);
    expect(liveMessageHandlers.size - before).toBe(2);
  });

  test("ignores messages from other windows or origins", async () => {
    const user = userEvent.setup();
    renderDialog();
    await popOut(user);

    post("closing", popupWindow());
    post("closing", popups[0], "https://elsewhere.example");
    post("deleted", popupWindow());

    expect(getMaterialsListing).not.toHaveBeenCalled();
    expect(getFieldMaterialsListings).not.toHaveBeenCalled();
  });

  test("closing pop-out A while list A is selected refreshes the selection", async () => {
    const user = userEvent.setup();
    renderDialog();
    await popOut(user);
    select(makeList(listA.id as number, FIELD_A));

    post("closing", popups[0]);

    await vi.waitFor(() => expect(setCurrentList).toHaveBeenCalledTimes(1));
    expect(getMaterialsListing).toHaveBeenCalledWith(listA.id, { makeCurrent: false });
    expect(materialsStore.currentList?.id).toBe(listA.id);
    expect(replaceListInField).not.toHaveBeenCalled();
  });

  test("closing pop-out A while list B is selected reloads list A into field A only", async () => {
    const user = userEvent.setup();
    renderDialog();
    await popOut(user);
    select(listB);
    await popOut(user);

    post("closing", popups[0]);

    await vi.waitFor(() => expect(replaceListInField).toHaveBeenCalledTimes(1));
    expect(getMaterialsListing).toHaveBeenCalledTimes(1);
    expect(replaceListInField.mock.calls[0][0].id).toBe(listA.id);
    expect(replaceListInField.mock.calls[0][1]).toBe(FIELD_A);
    expect(setCurrentList).not.toHaveBeenCalled();
    expect(materialsStore.currentList).toBe(listB);
  });

  test("a reload that arrives after list B was selected leaves B selected", async () => {
    const user = userEvent.setup();
    renderDialog();
    await popOut(user);
    const respond = deferNextResponse();

    post("closing", popups[0]);
    select(listB);
    respond(listA.id as number);

    await vi.waitFor(() => expect(replaceListInField).toHaveBeenCalledTimes(1));
    expect(replaceListInField.mock.calls[0][1]).toBe(FIELD_A);
    expect(setCurrentList).not.toHaveBeenCalled();
    expect(materialsStore.currentList).toBe(listB);
  });

  test("deleting the selected list clears it and closes the dialog", async () => {
    const user = userEvent.setup();
    renderDialog();
    await popOut(user);
    // A reload replaced the selected list with a fresh object of the same list.
    select(makeList(listA.id as number, FIELD_A));

    post("deleted", popups[0]);

    expect(setCurrentList).toHaveBeenCalledWith(undefined);
    expect(setOpen).toHaveBeenCalledWith(false);
    expect(getFieldMaterialsListings).toHaveBeenCalledWith(FIELD_A);

    post("closing", popups[0]);
    expect(getMaterialsListing).not.toHaveBeenCalled();
  });

  test("deleting list A keeps list C open in the same field and drops A's reloads", async () => {
    const user = userEvent.setup();
    renderDialog();
    for (let i = 0; i < 3; i++) await popOut(user);
    const respond = deferNextResponse();
    post("closing", popups[0]);
    select(listC);

    post("deleted", popups[1]);
    respond(listA.id as number);
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(getFieldMaterialsListings).toHaveBeenCalledWith(FIELD_A);
    expect(setOpen).not.toHaveBeenCalled();
    expect(setCurrentList).not.toHaveBeenCalled();
    expect(replaceListInField).not.toHaveBeenCalled();
    expect(materialsStore.currentList).toBe(listC);

    post("closing", popups[2]);
    expect(getMaterialsListing).toHaveBeenCalledTimes(1);
  });

  test("removes handlers on unmount", async () => {
    const user = userEvent.setup();
    const { unmount } = renderDialog();
    await popOut(user);
    unmount();

    post("closing", popups[0]);

    expect(getMaterialsListing).not.toHaveBeenCalled();
  });
});
