import "@/stores/stores/RootStore";
import { autorun, getObserverTree, runInAction } from "mobx";
import { describe, expect, test } from "vitest";
import type { Location } from "@/stores/definitions/Container";
import LocationModel from "../../LocationModel";
import { containerAttrs, makeMockContainer } from "./mocking";

const gridBox = () =>
  makeMockContainer({
    cType: "GRID",
    gridLayout: { columnsNumber: 3, rowsNumber: 2, columnsLabelType: "N123", rowsLabelType: "ABC" },
    locationsCount: 6,
    locations: [{ id: 11, coordX: 2, coordY: 1, content: containerAttrs({ id: 9, globalId: "IC9", name: "Rack" }) }],
  });

describe("findLocation", () => {
  test("GRID container finds a location by coordinates and returns undefined for a missing one", () => {
    const box = gridBox();
    expect(box.findLocation(2, 1)?.id).toBe(11);
    expect(box.findLocation(3, 2)).toMatchObject({ coordX: 3, coordY: 2 });
    expect(box.findLocation(99, 99)).toBeUndefined();
  });

  test("LIST container finds a location by coordinates", () => {
    const list = makeMockContainer({
      cType: "LIST",
      locations: [
        { id: 21, coordX: 1, coordY: 5, content: null },
        { id: 22, coordX: 1, coordY: 2, content: null },
      ],
    });
    expect(list.findLocation(1, 2)?.id).toBe(22);
    expect(list.findLocation(2, 1)).toBeUndefined();
  });

  test("returns the new location after the locations array is replaced", () => {
    const list = makeMockContainer({ cType: "LIST", locations: [] });
    const replacement = new LocationModel({ id: 31, coordX: 4, coordY: 4, content: null, parentContainer: list });
    runInAction(() => {
      list.locations = [replacement];
    });
    expect(list.findLocation(4, 4)).toBe(replacement);
  });

  test("an observer of findLocation alone re-runs when the matching location is replaced", () => {
    const box = gridBox();
    const original = box.findLocation(2, 1);
    const replacement = new LocationModel({ id: 12, coordX: 2, coordY: 1, content: null, parentContainer: box });
    const seen: Array<Location | undefined> = [];
    const dispose = autorun(() => {
      seen.push(box.findLocation(2, 1));
    });
    const indexObservers = getObserverTree(box, "locationsByCoord").observers;
    runInAction(() => {
      box.locations = (box.locations ?? []).map((l) => (l === original ? replacement : l));
    });
    dispose();
    expect(seen).toHaveLength(2);
    expect(seen[0]).toBe(original);
    expect(seen[1]).toBe(replacement);
    expect(indexObservers).not.toHaveLength(0);
  });

  test("IMAGE container looks locations up without building the coordinate index", () => {
    const image = makeMockContainer({
      cType: "IMAGE",
      locations: [
        { id: 41, coordX: 10, coordY: 20, content: null },
        { id: 42, coordX: 30, coordY: 40, content: null },
      ],
    });
    let found: Location | undefined;
    const dispose = autorun(() => {
      found = image.findLocation(30, 40);
    });
    const indexObservers = getObserverTree(image, "locationsByCoord").observers;
    dispose();
    expect(found?.id).toBe(42);
    expect(indexObservers).toBeUndefined();
  });
});
