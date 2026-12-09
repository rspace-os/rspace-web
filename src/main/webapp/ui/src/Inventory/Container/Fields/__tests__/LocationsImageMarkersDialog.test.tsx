import { ThemeProvider } from "@mui/material/styles";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { runInAction } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import {
  installImageStore,
  resetImageMocks,
} from "../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking";
import { makeMockSubSample } from "../../../../stores/models/__tests__/SubSampleModel/mocking";
import LocationModel from "../../../../stores/models/LocationModel";
import { fakeObjectUrls, imageServer } from "../../../../stores/stores/__tests__/imageStoreTesting";
import { makeMockRootStore } from "../../../../stores/stores/__tests__/RootStore/mocking";
import ImageStore from "../../../../stores/stores/ImageStore";
import type { RootStore } from "../../../../stores/stores/RootStore";
import { storesContext } from "../../../../stores/stores-context";
import materialTheme from "../../../../theme";
import LocationsImageMarkersDialog from "../LocationsImageMarkersDialog";

vi.mock("../../../../common/InvApiService", async () => ({
  default: (await import("../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking")).api,
}));
vi.mock("../../../../stores/stores/getRootStore", async () => {
  const { mockRootStore } = await import("../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../Content/ImageView/PlaceMarkers/ContentImage", () => ({
  default: vi.fn(() => <div data-testid="ContentImage" />),
}));

describe("LocationsImageMarkersDialog", () => {
  let urls: ReturnType<typeof fakeObjectUrls>;
  let images: ReturnType<typeof imageServer>;

  beforeEach(() => {
    resetImageMocks();
    urls = fakeObjectUrls();
    images = imageServer();
    const store = new ImageStore({} as RootStore);
    store.maxFullImageBytes = 10;
    installImageStore(store);
    // jsdom lacks scrollIntoView, which tapping a marker calls on its card.
    HTMLElement.prototype.scrollIntoView = () => {};
  });
  afterEach(() => {
    vi.restoreAllMocks();
  });

  test("selecting a marker keeps the image that a detailed card shows", async () => {
    const user = userEvent.setup();
    images.serve("/images/a", 40);
    const subsample = makeMockSubSample({ id: 1, globalId: "SS1", _links: [{ link: "/images/a", rel: "image" }] });
    // Loaded while something else pins it, so the card's pin-only hook has an image to keep.
    const releaseLoader = subsample.retainImage("image");
    await subsample.ensureImage("image");
    const shown = subsample.image;
    expect(urls.decodes(shown)).toBe(true);
    const getsBefore = images.gets("/images/a");

    const container = makeMockContainer({ cType: "IMAGE", locations: [] });
    runInAction(() => {
      container.locations = [
        new LocationModel({ id: null, coordX: 1, coordY: 1, content: subsample, parentContainer: container }),
        new LocationModel({ id: null, coordX: 2, coordY: 2, content: null, parentContainer: container }),
      ];
    });
    const { unmount } = render(
      <ThemeProvider theme={materialTheme}>
        <storesContext.Provider value={makeMockRootStore({ searchStore: { activeResult: container } })}>
          <LocationsImageMarkersDialog open close={() => {}} />
        </storesContext.Provider>
      </ThemeProvider>,
    );
    await user.click(screen.getByRole("tab", { name: /detailed/i }));
    const cards = screen.getAllByRole("listitem");
    expect(within(cards[0]).getByRole("img")).toHaveAttribute("src", shown);
    releaseLoader();
    expect(urls.decodes(shown)).toBe(true);

    await user.click(within(cards[1]).getByRole("heading"));

    expect(urls.decodes(shown)).toBe(true);
    expect(subsample.image).toBe(shown);
    expect(within(screen.getAllByRole("listitem")[0]).getByRole("img")).toHaveAttribute("src", shown);
    expect(images.gets("/images/a")).toBe(getsBefore);

    unmount();

    expect(urls.decodes(shown)).toBe(false);
  });
});
