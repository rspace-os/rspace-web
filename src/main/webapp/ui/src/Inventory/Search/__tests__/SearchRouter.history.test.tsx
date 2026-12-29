/*
 * @vitest-environment jsdom
 */

import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useContext } from "react";
import { MemoryRouter, Route, Routes, useNavigate } from "react-router";
import { beforeEach, describe, expect, test, vi } from "vitest";
import RouterNavigationContext from "../../components/RouterNavigationContext";
import SearchRouter from "../SearchRouter";

const { search } = vi.hoisted(() => ({
  search: {
    setupAndPerformInitialSearch: vi.fn(),
    activeResult: null,
    filteredResults: [],
    overrideSearchOnFilter: null,
  },
}));

vi.mock("../../../stores/use-stores", () => ({
  default: () => ({
    searchStore: { search },
    uiStore: { addAlert: vi.fn(), setVisiblePanel: vi.fn(), isVerySmall: false, isSmall: false },
  }),
}));
vi.mock("../../../hooks/api/useUiPreference", () => ({
  UiPreferences: ({ children }: { children: React.ReactNode }) => children,
}));
vi.mock("../../components/Layout/Header", () => ({ default: () => null }));
vi.mock("../../components/Layout/Sidebar", () => ({ default: () => null }));
vi.mock("../RightPanelView", () => ({ default: () => null }));
vi.mock("../../components/Layout/Layout2x1", () => ({
  default: ({ colLeft }: { colLeft: React.ReactNode }) => colLeft,
}));
// Stands in for the search UI: in-app navigation goes through the page's NavigateContext.
vi.mock("../LeftPanelView", async () => {
  const NavigateContext = (await import("../../../stores/contexts/Navigate")).default;
  return {
    default: () => {
      const navigate = useContext(NavigateContext).useNavigate();
      const routerNavigate = useNavigate();
      return (
        <>
          <button
            type="button"
            aria-label="Search"
            onClick={() => navigate("/inventory/search?query=new&resultType=SAMPLE")}
          />
          <button type="button" aria-label="Back" onClick={() => void routerNavigate(-1)} />
        </>
      );
    },
  };
});

function renderAt(initialEntries: Array<string>) {
  render(
    <MemoryRouter initialEntries={initialEntries} initialIndex={initialEntries.length - 1}>
      <RouterNavigationContext>
        <Routes>
          <Route path="/inventory/search/*" element={<SearchRouter />} />
        </Routes>
      </RouterNavigationContext>
    </MemoryRouter>,
  );
}

const searchedParams = () => search.setupAndPerformInitialSearch.mock.calls.map(([params]) => params);

describe("SearchRouter", () => {
  beforeEach(() => {
    search.setupAndPerformInitialSearch.mockReset().mockResolvedValue(undefined);
  });

  test("Back reruns the search for the restored URL", async () => {
    const user = userEvent.setup();
    renderAt(["/inventory/search?resultType=SAMPLE", "/inventory/search?query=old&resultType=SAMPLE"]);
    expect(searchedParams()).toEqual([{ query: "old", resultType: "SAMPLE" }]);

    await user.click(screen.getByRole("button", { name: "Back" }));

    expect(searchedParams()).toEqual([{ query: "old", resultType: "SAMPLE" }, { resultType: "SAMPLE" }]);
  });

  test("an in-app navigation searches once", async () => {
    const user = userEvent.setup();
    renderAt(["/inventory/search?resultType=SAMPLE"]);

    await user.click(screen.getByRole("button", { name: "Search" }));

    expect(searchedParams()).toEqual([{ resultType: "SAMPLE" }, { query: "new", resultType: "SAMPLE" }]);
  });
});
