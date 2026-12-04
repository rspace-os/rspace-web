import "@/stores/stores/RootStore";
import { autorun, runInAction } from "mobx";
import { describe, expect, test } from "vitest";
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

  test("the coordinate index is cached while observed", () => {
    const box = gridBox();
    const maps: Array<unknown> = [];
    const dispose = autorun(() => {
      maps.push(box.locationsByCoord);
      box.findLocation(2, 1);
      maps.push(box.locationsByCoord);
    });
    dispose();
    expect(maps[0]).toBeInstanceOf(Map);
    expect(maps[0]).toBe(maps[1]);
  });
});
