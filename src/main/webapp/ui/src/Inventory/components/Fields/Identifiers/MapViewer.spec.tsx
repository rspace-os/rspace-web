import { cleanup, render } from "@testing-library/react";
import { Map as LeafletMap, TileLayer } from "leaflet";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { MapViewerWithAllShapes, MapViewerWithPointOnly } from "./MapViewer.story";
import { MapViewerPage } from "./pageObjects/MapViewerPage";

const BLANK_TILE = "data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw==";

describe("MapViewer", () => {
  beforeEach(() => {
    // Keep the tests off the OpenStreetMap tile servers.
    vi.spyOn(TileLayer.prototype, "getTileUrl").mockReturnValue(BLANK_TILE);
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  test("shows the point, box and polygon on one map with the tile attribution", async () => {
    render(<MapViewerWithAllShapes />);
    const map = new MapViewerPage();

    await expect.element(map.map).toBeInTheDocument();
    expect(map.map.elements()).toHaveLength(1);
    await expect.element(map.point).toBeVisible();
    await expect.element(map.box).toBeVisible();
    await expect.element(map.polygon).toBeVisible();
    expect(map.shapes.elements()).toHaveLength(3);
    await expect.element(map.attribution).toBeInTheDocument();
  });

  test("each switch hides and shows its own shape", async () => {
    render(<MapViewerWithAllShapes />);
    const map = new MapViewerPage();
    await expect.element(map.polygon).toBeInTheDocument();

    await map.toggle(map.pointSwitch);
    await expect.element(map.point).not.toBeInTheDocument();
    await expect.element(map.box).toBeInTheDocument();

    await map.toggle(map.boxSwitch);
    await expect.element(map.box).not.toBeInTheDocument();
    await expect.element(map.polygon).toBeInTheDocument();

    await map.toggle(map.polygonSwitch);
    await expect.element(map.polygon).not.toBeInTheDocument();
    expect(map.shapes.elements()).toHaveLength(0);

    await map.toggle(map.pointSwitch);
    await expect.element(map.point).toBeInTheDocument();
    expect(map.shapes.elements()).toHaveLength(1);

    await map.toggle(map.boxSwitch);
    await expect.element(map.box).toBeInTheDocument();
    expect(map.shapes.elements()).toHaveLength(2);

    await map.toggle(map.polygonSwitch);
    await expect.element(map.polygon).toBeInTheDocument();
    expect(map.shapes.elements()).toHaveLength(3);
  });

  test("unmounting tears down the map", async () => {
    const remove = vi.spyOn(LeafletMap.prototype, "remove");
    const { unmount } = render(<MapViewerWithAllShapes />);
    await expect.element(new MapViewerPage().map).toBeInTheDocument();

    unmount();

    expect(remove).toHaveBeenCalledTimes(1);
  });

  test("incomplete box and polygon are not drawn and cannot be switched on", async () => {
    render(<MapViewerWithPointOnly />);
    const map = new MapViewerPage();

    await expect.element(map.point).toBeInTheDocument();
    await expect.element(map.pointSwitch).toBeEnabled();
    await expect.element(map.boxSwitch).toBeDisabled();
    await expect.element(map.polygonSwitch).toBeDisabled();
    expect(map.shapes.elements()).toHaveLength(1);
  });
});
