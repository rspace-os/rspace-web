import { render, screen } from "@testing-library/react";
import { runInAction } from "mobx";
import type React from "react";
import { describe, expect, test, vi } from "vitest";
import { makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import type ContainerModel from "../../../../stores/models/ContainerModel";
import { makeMockRootStore } from "../../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../../stores/stores-context";
import Content from "../Content";

vi.mock("../../../Search/Search", () => ({ default: () => null }));
vi.mock("../../../Search/SearchView", () => ({ default: () => null }));
vi.mock("../ContentContextMenu", () => ({ default: () => null }));
vi.mock("../../../components/InnerSearchNavigationContext", () => ({
  default: ({ children }: { children: React.ReactNode }) => children,
}));
vi.mock("../../../components/Layout/Layout2x1", () => ({ useIsSingleColumnLayout: () => false }));

function renderContent(container: ContainerModel) {
  return render(
    <storesContext.Provider
      value={makeMockRootStore({
        searchStore: { activeResult: container },
        uiStore: { isTouchDevice: false },
      })}
    >
      <Content />
    </storesContext.Provider>,
  );
}

describe("Content", () => {
  test("warns that an image container without a locations image has none", () => {
    renderContent(makeMockContainer({ cType: "IMAGE" }));
    expect(screen.getByText("inventory:container.content.locationsAlert")).toBeInTheDocument();
  });

  test("does not warn while the locations image is downloading", () => {
    const container = makeMockContainer({ cType: "IMAGE" });
    runInAction(() => {
      container.locationsImageLoading = true;
    });
    renderContent(container);
    expect(screen.queryByText("inventory:container.content.locationsAlert")).not.toBeInTheDocument();
  });
});
