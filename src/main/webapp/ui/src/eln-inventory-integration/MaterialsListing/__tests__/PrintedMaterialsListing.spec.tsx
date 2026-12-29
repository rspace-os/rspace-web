import { cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";
import { makeListOfMaterials, PrintedMaterialsListingStory } from "./PrintedMaterialsListing.story";

afterEach(cleanup);

// Synchronous DOM reads rather than retrying locators: the rows must exist in
// the same task as beforeprint, before the browser takes its print snapshot.
const rowCount = () => document.querySelectorAll("tr").length;
const materialNames = () => Array.from(document.querySelectorAll("td"), (cell) => cell.textContent ?? "").join(" ");

describe("PrintedMaterialsListing", () => {
  test("mounts every list on beforeprint and removes it on afterprint", async () => {
    const lists = [makeListOfMaterials(1, "List one", 3), makeListOfMaterials(2, "List two", 2)];
    render(<PrintedMaterialsListingStory lists={lists} />);
    expect(rowCount()).toBe(0);

    window.dispatchEvent(new Event("beforeprint"));
    expect(rowCount()).toBe(2 + 3 + 2);
    for (const name of ["Subsample 100", "Subsample 101", "Subsample 102", "Subsample 200", "Subsample 201"]) {
      expect(materialNames()).toContain(name);
    }

    window.dispatchEvent(new Event("afterprint"));
    await expect.poll(rowCount).toBe(0);
  });
});
