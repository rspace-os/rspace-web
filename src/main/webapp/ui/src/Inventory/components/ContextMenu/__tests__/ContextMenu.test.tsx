import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { act, render, screen } from "@testing-library/react";
import { Profiler } from "react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { makeMockSubSample } from "@/stores/models/__tests__/SubSampleModel/mocking";
import { makeMockRootStore } from "@/stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "@/stores/stores-context";
import materialTheme from "@/theme";
import contextActions from "../ContextActions";
import ContextMenu from "../ContextMenu";

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: { getUnit: () => ({ label: "ml" }) },
    searchStore: { activeResult: null },
  }),
}));
vi.mock("../useProcessAvailable", () => ({ useProcessAvailable: () => false }));
// Wrapped so that each call counts one run of the ContextMenu body.
vi.mock("../ContextActions", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../ContextActions")>();
  return { default: vi.fn(actual.default) };
});
const menuBodyRenders = vi.mocked(contextActions);

class FakeIntersectionObserver {
  static instances: Array<FakeIntersectionObserver> = [];
  readonly callback: IntersectionObserverCallback;
  readonly targets: Array<Element> = [];
  constructor(callback: IntersectionObserverCallback) {
    this.callback = callback;
    FakeIntersectionObserver.instances.push(this);
  }
  observe(target: Element): void {
    this.targets.push(target);
  }
  unobserve(): void {}
  disconnect(): void {}
  takeRecords(): Array<IntersectionObserverEntry> {
    return [];
  }
}

function deliver(ratios: Map<Element, number>): void {
  const io = FakeIntersectionObserver.instances.at(-1);
  if (!io) throw new Error("No IntersectionObserver was created");
  const entries = io.targets.map((target) => ({ target, intersectionRatio: ratios.get(target) ?? 1 }));
  act(() => {
    io.callback(entries as Array<IntersectionObserverEntry>, io as unknown as IntersectionObserver);
  });
}

beforeEach(() => {
  FakeIntersectionObserver.instances = [];
  vi.stubGlobal("IntersectionObserver", FakeIntersectionObserver);
  // jsdom has no layout: every button fits in the container on first measurement.
  vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(function (this: HTMLElement) {
    return new DOMRect(0, 0, this.hasAttribute("data-idx") ? 100 : 1000, 40);
  });
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

function renderMenu() {
  const onRender = vi.fn();
  const rootStore = makeMockRootStore({
    searchStore: {
      activeResult: null,
      search: { processingContextActions: false, fetcher: { basketSearch: false }, editLoading: "no" },
    },
  });
  render(
    <ThemeProvider theme={materialTheme}>
      <storesContext.Provider value={rootStore}>
        <Profiler id="menu" onRender={onRender}>
          <ContextMenu
            selectedResults={[makeMockSubSample()]}
            menuID="results"
            onSelectOptions={[{ text: "Select all", selection: () => {} }]}
            paddingTop={false}
            basketSearch={false}
          />
        </Profiler>
      </storesContext.Provider>
    </ThemeProvider>,
  );
  return { onRender };
}

const editButton = () => screen.queryByRole("button", { name: "common:actions.edit" });
const moreButton = () => screen.getByRole("button", { name: "inventory:contextMenu.actions.more" });

describe("ContextMenu overflow", () => {
  test("an observer report that leaves the overflowing buttons unchanged does not re-render the menu", () => {
    const { onRender } = renderMenu();
    expect(editButton()).toBeInTheDocument();
    menuBodyRenders.mockClear();

    deliver(new Map());
    expect(menuBodyRenders).not.toHaveBeenCalled();

    // React may commit an empty update for the first same-state update after mount; later ones commit nothing.
    onRender.mockClear();
    deliver(new Map());
    expect(onRender).not.toHaveBeenCalled();
    expect(menuBodyRenders).not.toHaveBeenCalled();
  });

  test("an observer report that changes which buttons overflow moves them into the menu and back", () => {
    renderMenu();
    const edit = editButton();
    const wrapper = edit?.closest("[data-idx]");
    if (!wrapper) throw new Error("Edit button is not in an overflow wrapper");
    expect(moreButton()).toBeDisabled();

    deliver(new Map([[wrapper, 0.5]]));
    expect(editButton()).not.toBeInTheDocument();
    expect(moreButton()).toBeEnabled();

    deliver(new Map([[wrapper, 1]]));
    expect(editButton()).toBeInTheDocument();
    expect(moreButton()).toBeDisabled();
  });
});
