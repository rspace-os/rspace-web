import "@/stores/stores/RootStore";
import "@/__tests__/__mocks__/matchMedia";
import { render } from "@testing-library/react";
import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import SearchContext from "../../../../stores/contexts/Search";
import { mockFactory } from "../../../../stores/definitions/__tests__/Factory/mocking";
import { makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import Search from "../../../../stores/models/Search";
import MoveInstructions from "../MoveInstructions";

vi.mock("../../../../common/InvApiService", () => ({
  default: {
    query: vi.fn(() => {
      return Promise.resolve({
        data: {
          id: 1,
          globalId: "IC1",
          attachments: [],
          _links: [],
          tags: null,
          permittedActions: ["UPDATE"],
          cType: "IMAGE",
          locations: [],
          barcodes: [],
          locationsCount: 0,
          contentSummary: {
            totalCount: 0,
            subSampleCount: 0,
            containerCount: 0,
          },
        },
      });
    }),
  },
}));
describe("MoveInstructions", () => {
  test("Visual container without locations image", async () => {
    const search = new Search({
      factory: mockFactory(),
    });
    const scopedResult = makeMockContainer({});
    vi.spyOn(scopedResult, "fetchImage").mockImplementation((name) => {
      if (name === "locationsImage") scopedResult.locationsImage = null;
      return Promise.resolve(null);
    });

    await scopedResult.fetchAdditionalInfo();
    const { container } = render(
      <SearchContext.Provider
        value={{
          search,
          differentSearchForSettingActiveResult: search,
          scopedResult,
        }}
      >
        <MoveInstructions />
      </SearchContext.Provider>,
    );
    expect(container).toHaveTextContent("inventory:moveToTarget.messages.visualContainerNoImage");
  });
  test("Visual container whose locations image is still downloading", () => {
    const search = new Search({
      factory: mockFactory(),
    });
    const scopedResult = makeMockContainer({ cType: "IMAGE" });
    runInAction(() => {
      scopedResult.locationsImageLoading = true;
    });
    const { container } = render(
      <SearchContext.Provider
        value={{
          search,
          differentSearchForSettingActiveResult: search,
          scopedResult,
        }}
      >
        <MoveInstructions />
      </SearchContext.Provider>,
    );
    expect(container).not.toHaveTextContent("inventory:moveToTarget.messages.visualContainerNoImage");
  });
  test("Visual container with locations image but without locations", async () => {
    const search = new Search({
      factory: mockFactory(),
    });
    const scopedResult = makeMockContainer({});
    vi.spyOn(scopedResult, "fetchImage").mockImplementation((name) => {
      if (name === "locationsImage") scopedResult.locationsImage = "foo";
      return Promise.resolve("foo");
    });
    /*
     * fetchAdditionalInfo is called so that _link gets converted to locationsImage
     */

    await scopedResult.fetchAdditionalInfo();
    const { container } = render(
      <SearchContext.Provider
        value={{
          search,
          differentSearchForSettingActiveResult: search,
          scopedResult,
        }}
      >
        <MoveInstructions />
      </SearchContext.Provider>,
    );
    expect(container).toHaveTextContent("inventory:moveToTarget.messages.visualContainerNoLocations");
  });
});
