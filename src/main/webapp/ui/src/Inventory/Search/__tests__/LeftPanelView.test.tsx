import { act, render, screen } from "@testing-library/react";
import { runInAction } from "mobx";
import type React from "react";
import { MemoryRouter } from "react-router";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { LandmarksProvider } from "@/components/LandmarksContext";
import NavigateContext from "../../../stores/contexts/Navigate";
import { mockFactory } from "../../../stores/definitions/__tests__/Factory/mocking";
import type { InventoryRecord } from "../../../stores/definitions/InventoryRecord";
import { makeMockContainer } from "../../../stores/models/__tests__/ContainerModel/mocking";
import { makeMockInstrument } from "../../../stores/models/__tests__/InstrumentModel/mocking";
import { makeMockSample } from "../../../stores/models/__tests__/SampleModel/mocking";
import {
  makeMockSubSample,
  makeMockSubSampleWithParentContainer,
} from "../../../stores/models/__tests__/SubSampleModel/mocking";
import Search from "../../../stores/models/Search";
import { makeMockRootStore } from "../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../stores/stores-context";
import LeftPanelView from "../LeftPanelView";

const renders = { search: 0, searchView: 0 };
const layout = { singleColumn: false };
let latestHandleSearch: (query: string) => void = () => {};

vi.mock("../../../common/InvApiService", () => ({ default: {} }));
vi.mock("../../../stores/stores/getRootStore", () => ({
  default: () => ({
    uiStore: { addAlert: () => {} },
    unitStore: { getUnit: () => ({ label: "ml" }) },
  }),
}));
vi.mock("../Search", () => ({
  default: ({
    handleSearch,
    searchbarAdornment,
  }: {
    handleSearch: (query: string) => void;
    searchbarAdornment: React.ReactNode;
  }) => {
    renders.search++;
    latestHandleSearch = handleSearch;
    return <section aria-label="search header">{searchbarAdornment}</section>;
  },
}));
vi.mock("../SearchView", () => ({
  default: () => {
    renders.searchView++;
    return null;
  },
}));
vi.mock("../../components/Breadcrumbs", () => ({
  default: ({ record }: { record: InventoryRecord }) => <nav aria-label="breadcrumbs">{record.globalId}</nav>,
}));
vi.mock("../../components/Layout/Layout2x1", () => ({
  useIsSingleColumnLayout: () => layout.singleColumn,
  RightPanelToggle: () => <button type="button" aria-label="toggle right panel" />,
}));

beforeEach(() => {
  renders.search = 0;
  renders.searchView = 0;
  layout.singleColumn = false;
});

type SearchState = {
  view?: "LIST" | "TREE";
  parentGlobalId?: string | null;
  results?: Array<InventoryRecord>;
  active?: InventoryRecord | null;
};

function makeSearch({ view = "LIST", parentGlobalId = null, results = [], active = null }: SearchState): Search {
  const search = new Search({ factory: mockFactory() });
  runInAction(() => {
    search.searchView = view;
    search.fetcher.parentGlobalId = parentGlobalId as Search["fetcher"]["parentGlobalId"];
    search.fetcher.results = results;
    search.activeResult = active;
  });
  return search;
}

function Page({ search, navigate = vi.fn() }: { search: Search; navigate?: (url: string) => void }) {
  return (
    <MemoryRouter>
      <LandmarksProvider>
        <NavigateContext.Provider value={{ useNavigate: () => navigate, useLocation: vi.fn() }}>
          <storesContext.Provider
            value={makeMockRootStore({
              searchStore: {
                search,
                get activeResult() {
                  return search.activeResult;
                },
              },
              uiStore: { alwaysVisibleSidebar: false },
            })}
          >
            <LeftPanelView />
          </storesContext.Provider>
        </NavigateContext.Provider>
      </LandmarksProvider>
    </MemoryRouter>
  );
}

function shownBreadcrumbs(): string | null {
  return screen.queryByRole("navigation", { name: "breadcrumbs" })?.textContent ?? null;
}

describe("LeftPanelView", () => {
  test("selecting another record re-renders neither the search header nor the results", () => {
    const a = makeMockSample({ id: 1, globalId: "SA1" });
    const b = makeMockSample({ id: 2, globalId: "SA2" });
    const search = makeSearch({ results: [a, b], active: a });
    render(<Page search={search} />);
    const before = { ...renders };

    act(() => {
      runInAction(() => {
        search.activeResult = b;
      });
    });

    expect(renders).toEqual(before);
  });

  test("renders the right panel toggle in the search header", () => {
    render(<Page search={makeSearch({})} />);

    expect(screen.getByRole("region", { name: "search header" })).toContainElement(
      screen.getByRole("button", { name: "toggle right panel" }),
    );
  });

  describe("breadcrumbs", () => {
    const sampleA = () => makeMockSample({ id: 1, globalId: "SA1" });
    const sampleB = () => makeMockSample({ id: 2, globalId: "SA2" });

    test.each<[string, boolean, () => SearchState, string | null]>([
      [
        "two columns, TREE container search with results",
        false,
        () => {
          const a = sampleA();
          return { view: "TREE", parentGlobalId: "IC1", results: [a], active: a };
        },
        "SA1",
      ],
      [
        "two columns, LIST container search with results",
        false,
        () => {
          const a = sampleA();
          return { view: "LIST", parentGlobalId: "IC1", results: [a], active: a };
        },
        null,
      ],
      [
        "two columns, TREE search outside a container",
        false,
        () => {
          const a = sampleA();
          return { view: "TREE", results: [a], active: a };
        },
        null,
      ],
      [
        "one column, active record in the results",
        true,
        () => {
          const a = sampleA();
          return { results: [a], active: a };
        },
        "SA1",
      ],
      ["one column, active record not in the results", true, () => ({ results: [sampleA()], active: sampleB() }), null],
      [
        "one column, TREE, subsample whose parent sample is in the results",
        true,
        () => {
          const subsample = makeMockSubSample();
          return { view: "TREE", results: [subsample.sample], active: subsample };
        },
        "SS1",
      ],
      [
        "one column, LIST, subsample whose parent sample is in the results",
        true,
        () => {
          const subsample = makeMockSubSample();
          return { view: "LIST", results: [subsample.sample], active: subsample };
        },
        null,
      ],
      [
        "one column, TREE, record whose parent container is in the results",
        true,
        () => ({
          view: "TREE",
          results: [makeMockContainer({ id: 2, globalId: "IC2" })],
          active: makeMockSubSampleWithParentContainer(),
        }),
        "SS1",
      ],
      [
        "one column, container search, active record elsewhere: first result",
        true,
        () => ({ parentGlobalId: "IC1", results: [sampleA(), sampleB()], active: makeMockSample({ globalId: "SA9" }) }),
        "SA1",
      ],
      [
        "one column, container search with no results",
        true,
        () => ({ parentGlobalId: "IC1", results: [], active: sampleA() }),
        null,
      ],
      ["one column, nothing selected", true, () => ({ results: [sampleA()], active: null }), null],
    ])("%s", (_, singleColumn, state, expected) => {
      layout.singleColumn = singleColumn;
      render(<Page search={makeSearch(state())} />);

      expect(shownBreadcrumbs()).toBe(expected);
    });

    test("follow the selection without re-rendering the panel", () => {
      layout.singleColumn = true;
      const a = sampleA();
      const b = sampleB();
      const search = makeSearch({ results: [a, b], active: a });
      render(<Page search={search} />);
      expect(shownBreadcrumbs()).toBe("SA1");

      act(() => {
        runInAction(() => {
          search.activeResult = b;
        });
      });

      expect(shownBreadcrumbs()).toBe("SA2");
    });

    /*
     * Behaviour fix: the parent-sample rule used to keep its value from the
     * last selected subsample, so a later record outside the results still
     * showed breadcrumbs in a one-column TREE view.
     */
    test("stop showing a subsample's parent-sample rule once another record is selected", () => {
      layout.singleColumn = true;
      const subsample = makeMockSubSample();
      const outside = makeMockSample({ id: 7, globalId: "SA7" });
      const search = makeSearch({ view: "TREE", results: [subsample.sample], active: subsample });
      render(<Page search={search} />);
      expect(shownBreadcrumbs()).toBe("SS1");

      act(() => {
        runInAction(() => {
          search.activeResult = outside;
        });
      });

      expect(shownBreadcrumbs()).toBeNull();
    });

    test("appear when the selected record's parent container arrives with its details", () => {
      layout.singleColumn = true;
      const container = makeMockContainer({ id: 2, globalId: "IC2" });
      const instrument = makeMockInstrument();
      const search = makeSearch({ view: "TREE", results: [container], active: instrument });
      render(<Page search={search} />);
      expect(shownBreadcrumbs()).toBeNull();

      act(() => {
        runInAction(() => {
          instrument.immediateParentContainer = container;
        });
      });

      expect(shownBreadcrumbs()).toBe("IN1");
    });

    test("follow a switch between one and two columns", () => {
      const a = sampleA();
      const search = makeSearch({ results: [a], active: a });
      const { rerender } = render(<Page search={search} />);
      expect(shownBreadcrumbs()).toBeNull();

      layout.singleColumn = true;
      rerender(<Page search={search} />);

      expect(shownBreadcrumbs()).toBe("SA1");
    });
  });

  describe("handleSearch", () => {
    test("searches all types and owners on the first query, using the latest navigate", () => {
      const search = makeSearch({});
      runInAction(() => {
        search.fetcher.resultType = "SAMPLE";
        search.fetcher.ownedBy = "alice";
      });
      const firstNavigate = vi.fn();
      const latestNavigate = vi.fn();
      const { rerender } = render(<Page search={search} navigate={firstNavigate} />);
      rerender(<Page search={search} navigate={latestNavigate} />);

      latestHandleSearch("buffer");

      expect(firstNavigate).not.toHaveBeenCalled();
      expect(latestNavigate).toHaveBeenCalledTimes(1);
      const [url] = latestNavigate.mock.calls[0] as [string];
      const params = new URL(url, "http://localhost").searchParams;
      expect(params.get("query")).toBe("buffer");
      // "ALL" and no owner are the defaults, so they are left out of the URL
      expect(params.get("resultType")).toBeNull();
      expect(params.get("ownedBy")).toBeNull();
    });

    test("does nothing for an empty query when there was none", () => {
      const navigate = vi.fn();
      render(<Page search={makeSearch({})} navigate={navigate} />);

      latestHandleSearch("");

      expect(navigate).not.toHaveBeenCalled();
    });
  });
});
