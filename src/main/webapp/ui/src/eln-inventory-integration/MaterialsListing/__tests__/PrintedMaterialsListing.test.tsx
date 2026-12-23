import { ThemeProvider } from "@mui/material/styles";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "../../../__tests__/helpers/silenceConsole";
import type { ListOfMaterials } from "../../../stores/models/MaterialsModel";
import SubSampleModel from "../../../stores/models/SubSampleModel";
import materialTheme from "../../../theme";
import PrintedMaterialsListing from "../PrintedMaterialsListing";
import { makeListOfMaterials } from "./PrintedMaterialsListing.story";

vi.mock("../../../common/InvApiService", () => ({ default: {} }));
vi.mock("../../../stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: {
      getUnit: () => ({
        id: 3,
        label: "mg",
        category: "mass",
        description: "",
      }),
      unitsOfCategory: () => [],
    },
    materialsStore: { canEdit: false },
  }),
}));

const renderListing = (lists: Array<ListOfMaterials>) =>
  render(
    <ThemeProvider theme={materialTheme}>
      <PrintedMaterialsListing listsOfMaterials={lists} />
    </ThemeProvider>,
  );

const hiddenRows = () => screen.queryAllByRole("row", { hidden: true });

type ChangeListener = (event: { matches: boolean }) => void;

const mockPrintMediaQuery = () => {
  const listeners = new Set<ChangeListener>();
  const query = {
    matches: false,
    media: "print",
    addEventListener: vi.fn((_type: string, listener: ChangeListener) => listeners.add(listener)),
    removeEventListener: vi.fn((_type: string, listener: ChangeListener) => listeners.delete(listener)),
  };
  vi.stubGlobal(
    "matchMedia",
    vi.fn(() => query),
  );
  return {
    query,
    change: (matches: boolean) => {
      query.matches = matches;
      for (const listener of listeners) listener({ matches });
    },
  };
};

describe("PrintedMaterialsListing", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("renders no material rows until printing starts", () => {
    renderListing([makeListOfMaterials(1, "List one", 3)]);
    expect(hiddenRows()).toHaveLength(0);
  });

  describe("on beforeprint", () => {
    let restoreConsole: () => void;
    beforeEach(() => {
      restoreConsole = silenceConsole(["error"], ["not wrapped in act"]);
    });
    afterEach(() => {
      restoreConsole();
    });

    test("renders every list and material synchronously, and removes them on afterprint", () => {
      renderListing([makeListOfMaterials(1, "List one", 3), makeListOfMaterials(2, "List two", 2)]);

      window.dispatchEvent(new Event("beforeprint"));

      // one header row per list plus one row per material, all committed before the print snapshot
      expect(hiddenRows()).toHaveLength(2 + 3 + 2);
      expect(screen.getByRole("heading", { name: "List one", hidden: true })).toBeInTheDocument();
      expect(screen.getByRole("heading", { name: "List two", hidden: true })).toBeInTheDocument();
      expect(screen.getAllByText("Subsample 201")[0]).toBeInTheDocument();

      act(() => window.dispatchEvent(new Event("afterprint")));
      expect(hiddenRows()).toHaveLength(0);
    });

    test("renders the rows when beforeprint fires inside a React onClick", () => {
      const consoleError = vi.spyOn(console, "error");
      render(
        <ThemeProvider theme={materialTheme}>
          <button type="button" aria-label="Print" onClick={() => window.dispatchEvent(new Event("beforeprint"))} />
          <PrintedMaterialsListing listsOfMaterials={[makeListOfMaterials(1, "List one", 3)]} />
        </ThemeProvider>,
      );

      fireEvent.click(screen.getByRole("button", { name: "Print" }));

      expect(hiddenRows()).toHaveLength(1 + 3);
      expect(consoleError.mock.calls.flat().join(" ")).not.toContain("flushSync");
      consoleError.mockRestore();
    });
  });

  test("a print media change mounts the copy synchronously and unmounts it", () => {
    const media = mockPrintMediaQuery();
    renderListing([makeListOfMaterials(1, "List one", 3)]);
    expect(hiddenRows()).toHaveLength(0);

    const restoreConsole = silenceConsole(["error"], ["not wrapped in act"]);
    media.change(true);
    expect(hiddenRows()).toHaveLength(1 + 3);
    restoreConsole();

    act(() => media.change(false));
    expect(hiddenRows()).toHaveLength(0);
  });

  test("afterprint keeps the copy while print media still matches", () => {
    const media = mockPrintMediaQuery();
    renderListing([makeListOfMaterials(1, "List one", 3)]);
    act(() => media.change(true));

    act(() => window.dispatchEvent(new Event("beforeprint")));
    act(() => window.dispatchEvent(new Event("afterprint")));
    expect(hiddenRows()).toHaveLength(1 + 3);

    act(() => media.change(false));
    expect(hiddenRows()).toHaveLength(0);
  });

  test("print media turning off between beforeprint and afterprint keeps the copy", () => {
    // the sequence Chromium's print preview fires while it builds the preview
    const media = mockPrintMediaQuery();
    renderListing([makeListOfMaterials(1, "List one", 3)]);

    act(() => window.dispatchEvent(new Event("beforeprint")));
    act(() => media.change(false));
    expect(hiddenRows()).toHaveLength(1 + 3);
    act(() => media.change(true));
    act(() => media.change(false));
    expect(hiddenRows()).toHaveLength(1 + 3);

    act(() => window.dispatchEvent(new Event("afterprint")));
    expect(hiddenRows()).toHaveLength(0);
  });

  test("removes the print listeners it added on unmount", () => {
    const media = mockPrintMediaQuery();
    const addEventListener = vi.spyOn(window, "addEventListener");
    const removeEventListener = vi.spyOn(window, "removeEventListener");
    const { unmount } = renderListing([makeListOfMaterials(1, "List one", 3)]);
    const added = (type: string) => addEventListener.mock.calls.find(([t]) => t === type)?.[1];
    const beforePrint = added("beforeprint");
    const afterPrint = added("afterprint");
    const [, mediaChange] = media.query.addEventListener.mock.calls[0];

    unmount();

    expect(beforePrint).toBeDefined();
    expect(afterPrint).toBeDefined();
    expect(removeEventListener).toHaveBeenCalledWith("beforeprint", beforePrint);
    expect(removeEventListener).toHaveBeenCalledWith("afterprint", afterPrint);
    expect(media.query.removeEventListener).toHaveBeenCalledWith("change", mediaChange);
    addEventListener.mockRestore();
    removeEventListener.mockRestore();
  });

  test("printing during an unsaved quantity edit keeps cancel working", () => {
    const list = makeListOfMaterials(1, "List one", 1);
    const [material] = list.materials;
    const record = material.invRec;
    if (!(record instanceof SubSampleModel)) throw new Error("expected a subsample");
    renderListing([list]);

    list.setEditingMode(true);
    material.toggleSelected();
    material.setEditing(true, false);
    material.setUsedQuantity(3, 3);
    material.updateQuantityEstimate();
    expect(material.usedQuantity?.numericValue).toBe(5);
    expect(record.quantity?.numericValue).toBe(7);

    const restoreConsole = silenceConsole(["error"], ["not wrapped in act"]);
    window.dispatchEvent(new Event("beforeprint"));
    expect(hiddenRows()).toHaveLength(1 + 1);
    restoreConsole();
    act(() => window.dispatchEvent(new Event("afterprint")));
    expect(hiddenRows()).toHaveLength(0);

    list.setEditingMode(false);
    expect(material.usedQuantity?.numericValue).toBe(2);
    expect(record.quantity?.numericValue).toBe(10);
  });
});
