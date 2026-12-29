import { ThemeProvider } from "@mui/material/styles";
import { treeItemClasses } from "@mui/x-tree-view/TreeItem";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { observable } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import SearchContext from "../../../../stores/contexts/Search";
import { mockFactory } from "../../../../stores/definitions/__tests__/Factory/mocking";
import { containerAttrs, makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import type ContainerModel from "../../../../stores/models/ContainerModel";
import Search from "../../../../stores/models/Search";
import { makeMockRootStore } from "../../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../../stores/stores-context";
import materialTheme from "../../../../theme";
import Layout2x1 from "../../Layout/Layout2x1";
import RecordTree from "../RecordTree";

const { setVisiblePanel } = vi.hoisted(() => ({ setVisiblePanel: vi.fn() }));

vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    searchStore: { search: {} },
    uiStore: { addAlert: () => {}, setVisiblePanel },
    authStore: { isSynchronizing: false },
    moveStore: {
      selectedResultsIncludesContainers: false,
      selectedResultsIncludesSubSamples: false,
      selectedResults: [],
    },
    peopleStore: { currentUser: { username: "user" } },
  }),
}));

vi.mock("../NavigateToNode", () => ({
  default: () => null,
}));

function containerWith(children: Array<ContainerModel>, globalId: string): ContainerModel {
  const container = makeMockContainer({ globalId, parentContainers: [containerAttrs({ globalId: "IC99" })] });
  container.contentSearch.cacheFetcher.results = children;
  vi.spyOn(container, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
  vi.spyOn(container, "loadChildren").mockImplementation(() => {});
  return container;
}

function renderTree(results: Array<ContainerModel>, { greyedOut = false, selected = false } = {}) {
  const search = new Search({ factory: mockFactory() });
  search.fetcher.setResults(results);
  if (selected) search.activeResult = results[0];
  if (greyedOut) search.alwaysFilterOut = () => true;
  const setActiveResult = vi.spyOn(search, "setActiveResult").mockImplementation(() => Promise.resolve());
  render(
    <ThemeProvider theme={materialTheme}>
      <SearchContext.Provider value={{ search, differentSearchForSettingActiveResult: search }}>
        <RecordTree />
      </SearchContext.Provider>
    </ThemeProvider>,
  );
  return { search, setActiveResult };
}

describe("RecordTree", () => {
  beforeEach(() => {
    setVisiblePanel.mockClear();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("Space on a focused row selects it", async () => {
    const user = userEvent.setup();
    const container = containerWith([], "IC1");
    const { setActiveResult } = renderTree([container]);

    await user.tab();
    await user.keyboard(" ");

    expect(setActiveResult).toHaveBeenCalledWith(container);
  });

  test("Enter on a row with no children selects it", async () => {
    const user = userEvent.setup();
    const container = containerWith([], "IC1");
    const { setActiveResult } = renderTree([container]);

    await user.tab();
    await user.keyboard("{Enter}");

    expect(setActiveResult).toHaveBeenCalledWith(container);
  });

  test.each([
    ["click", null],
    ["Space", " "],
    ["Enter", "{Enter}"],
  ])("%s on the already selected leaf shows its details without reselecting it", async (_, key) => {
    const user = userEvent.setup();
    const container = containerWith([], "IC1");
    const { setActiveResult } = renderTree([container], { selected: true });

    if (key === null) {
      // biome-ignore lint/style/noNonNullAssertion: every row renders a label
      await user.click(screen.getByRole("treeitem").querySelector<HTMLElement>(`.${treeItemClasses.label}`)!);
    } else {
      await user.tab();
      await user.keyboard(key);
    }

    expect(setVisiblePanel).toHaveBeenCalledWith("right");
    expect(setActiveResult).not.toHaveBeenCalled();
  });

  test.each([
    ["moves focus to its details when they replace the tree", 500],
    ["keeps focus on the row when the details are shown beside the tree", 1600],
  ])("Enter on the already selected row %s", async (_, viewportWidth) => {
    vi.stubGlobal("innerWidth", viewportWidth);
    const user = userEvent.setup();
    const container = containerWith([], "IC1");
    const search = new Search({ factory: mockFactory() });
    search.fetcher.setResults([container]);
    search.activeResult = container;
    const uiStore = observable({
      visiblePanel: "left",
      setVisiblePanel(panel: "left" | "right") {
        this.visiblePanel = panel;
      },
    });
    render(
      <ThemeProvider theme={materialTheme}>
        <storesContext.Provider value={makeMockRootStore({ uiStore })}>
          <Layout2x1
            colLeft={
              <SearchContext.Provider value={{ search, differentSearchForSettingActiveResult: search }}>
                <RecordTree />
              </SearchContext.Provider>
            }
            colRight="details"
          />
        </storesContext.Provider>
      </ThemeProvider>,
    );

    await user.tab();
    const row = screen.getByRole("treeitem");
    await user.keyboard("{Enter}");

    expect(uiStore.visiblePanel).toBe("right");
    if (viewportWidth === 500) {
      expect(row).not.toBeVisible();
      expect(screen.getByText("details")).toHaveFocus();
    } else {
      expect(row).toHaveFocus();
    }
  });

  test.each([
    ["Space", " "],
    ["Enter", "{Enter}"],
  ])("%s on the already selected parent shows its details and preserves expansion behavior", async (_, key) => {
    const user = userEvent.setup();
    const container = containerWith([containerWith([], "IC2")], "IC1");
    const { setActiveResult } = renderTree([container], { selected: true });

    await user.tab();
    const row = screen.getByRole("treeitem");
    expect(row).toHaveAttribute("aria-expanded", "false");

    await user.keyboard(key);

    expect(setVisiblePanel).toHaveBeenCalledWith("right");
    expect(setActiveResult).not.toHaveBeenCalled();
    expect(row).toHaveAttribute("aria-expanded", key === "{Enter}" ? "true" : "false");
    setVisiblePanel.mockClear();

    await user.keyboard(key);

    expect(setVisiblePanel).toHaveBeenCalledWith("right");
    expect(setActiveResult).not.toHaveBeenCalled();
    expect(row).toHaveAttribute("aria-expanded", "false");
  });

  test.each([
    ["Space", " "],
    ["Enter", "{Enter}"],
  ])("%s on an already selected disabled row does not show its details", async (_, key) => {
    const user = userEvent.setup();
    const container = containerWith([], "IC1");
    const { setActiveResult } = renderTree([container], { greyedOut: true, selected: true });

    await user.tab();
    await user.keyboard(key);

    expect(setVisiblePanel).not.toHaveBeenCalled();
    expect(setActiveResult).not.toHaveBeenCalled();
  });

  test("A click on the expand arrow does not select the row", async () => {
    const user = userEvent.setup();
    const container = containerWith([containerWith([], "IC2")], "IC1");
    const { setActiveResult } = renderTree([container]);

    const row = screen.getAllByRole("treeitem")[0];
    // biome-ignore lint/style/noNonNullAssertion: the row has children, so the expand arrow is rendered
    await user.click(row.querySelector<HTMLElement>(`.${treeItemClasses.iconContainer}`)!);

    expect(setActiveResult).not.toHaveBeenCalled();
  });

  test("Space on a greyed-out row does not select it and does not scroll", async () => {
    const user = userEvent.setup();
    const { setActiveResult } = renderTree([containerWith([], "IC1")], { greyedOut: true });

    await user.tab();
    const row = screen.getByRole("treeitem");
    expect(row).toHaveFocus();
    const space = new KeyboardEvent("keydown", { key: " ", bubbles: true, cancelable: true });
    act(() => {
      row.dispatchEvent(space);
    });

    expect(space.defaultPrevented).toBe(true);
    expect(setActiveResult).not.toHaveBeenCalled();
  });

  test("Enter on a greyed-out row with children still expands it", async () => {
    const user = userEvent.setup();
    const container = containerWith([containerWith([], "IC2")], "IC1");
    const { setActiveResult } = renderTree([container], { greyedOut: true });

    await user.tab();
    await user.keyboard("{Enter}");

    expect(await screen.findByTestId("recordTreeNode_IC2")).toBeInTheDocument();
    expect(setActiveResult).not.toHaveBeenCalled();
  });
});
