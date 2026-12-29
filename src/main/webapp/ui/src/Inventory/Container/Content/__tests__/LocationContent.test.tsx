import "@/stores/stores/RootStore";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import SearchContext from "@/stores/contexts/Search";
import { containerAttrs, makeMockContainer } from "@/stores/models/__tests__/ContainerModel/mocking";
import type ContainerModel from "@/stores/models/ContainerModel";
import { fakeObjectUrls, imageServer } from "@/stores/stores/__tests__/imageStoreTesting";
import materialTheme from "@/theme";
import ContentGrid from "../GridView/ContentGrid";

const coordinates = [
  [1, 1],
  [2, 1],
  [1, 2],
  [2, 2],
] as const;

/** A 2x2 grid box whose four racks each have their own thumbnail and full image. */
const boxOfRacksWithImages = () =>
  makeMockContainer({
    id: 1,
    globalId: "IC1",
    name: "Box",
    cType: "GRID",
    gridLayout: { columnsNumber: 2, rowsNumber: 2, columnsLabelType: "N123", rowsLabelType: "ABC" },
    locationsCount: 4,
    contentSummary: { totalCount: 4, subSampleCount: 0, containerCount: 4, instrumentCount: 0 },
    locations: coordinates.map(([coordX, coordY], i) => ({
      id: 11 + i,
      coordX,
      coordY,
      content: containerAttrs({
        id: 20 + i,
        globalId: `IC${20 + i}`,
        name: `Rack ${i}`,
        _links: [
          { link: `/images/thumbnail${i}`, rel: "thumbnail" },
          { link: `/images/full${i}`, rel: "image" },
        ],
      }),
    })),
  });

function renderGrid(box: ContainerModel) {
  render(
    <ThemeProvider theme={materialTheme}>
      <SearchContext.Provider
        value={{
          search: box.contentSearch,
          scopedResult: box,
          differentSearchForSettingActiveResult: box.contentSearch,
        }}
      >
        <ContentGrid />
      </SearchContext.Provider>
    </ThemeProvider>,
  );
}

describe("LocationContent", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("shows each content's thumbnail in a populated grid and requests no full image", async () => {
    const urls = fakeObjectUrls();
    const images = imageServer();
    for (const i of coordinates.keys()) {
      images.serve(`/images/thumbnail${i}`, 10 + i);
      images.serve(`/images/full${i}`, 1000);
    }

    renderGrid(boxOfRacksWithImages());

    await vi.waitFor(() => {
      const shown = screen.getAllByRole("cell").map((cell) => cell.querySelector("img")?.getAttribute("src") ?? "");
      expect(shown.map((src) => urls.sizeOf(src))).toEqual([10, 11, 12, 13]);
    });
    for (const i of coordinates.keys()) expect(images.gets(`/images/full${i}`)).toBe(0);
  });
});
