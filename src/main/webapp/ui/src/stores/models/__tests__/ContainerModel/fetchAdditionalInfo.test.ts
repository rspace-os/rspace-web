import { reaction } from "mobx";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { blobUrlOf, images, resetImageMocks, server } from "../InventoryBaseRecord/imageMocking";
import { containerAttrs, makeMockContainer } from "./mocking";

vi.mock("../../../../common/InvApiService", async () => ({
  default: (await import("../InventoryBaseRecord/imageMocking")).api,
}));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("../InventoryBaseRecord/imageMocking");
  return { default: () => mockRootStore };
});

const locationsImage = (link: string) => ({ link, rel: "locationsImage" });
const imageContainer = (links: Array<{ link: string; rel: string }>) =>
  containerAttrs({ cType: "IMAGE", _links: links });

describe("fetchAdditionalInfo", () => {
  beforeEach(() => {
    resetImageMocks();
  });

  test("Subsequent invocations await the completion of prior in-progress invocations.", async () => {
    const container = makeMockContainer();
    server.record = containerAttrs();
    let firstCallDone = false;
    await container.fetchAdditionalInfo().then(() => {
      firstCallDone = true;
    });
    await container.fetchAdditionalInfo();
    /*
     * The second call should not have resolved until the first resolved and
     * set firstCallDone to true
     */
    expect(firstCallDone).toBe(true);
  });

  test("does not toggle loading again for the locations image", async () => {
    const container = makeMockContainer({ cType: "IMAGE" });
    server.record = imageContainer([locationsImage("/L")]);
    const loadingChanges: Array<boolean> = [];
    const dispose = reaction(
      () => container.loading,
      (loading) => loadingChanges.push(loading),
    );

    await container.fetchAdditionalInfo();
    dispose();

    expect(loadingChanges).toEqual([true, false]);
    expect(container.locationsImageLoading).toBe(true);
    await images.resolve("/L");
    expect(container.locationsImage).toBe(blobUrlOf("/L"));
    expect(container.locationsImageLoading).toBe(false);
  });

  test("keeps the locations image on a refresh with the same link", async () => {
    const container = makeMockContainer({ cType: "IMAGE" });
    server.record = imageContainer([locationsImage("/L")]);
    await container.fetchAdditionalInfo();
    await images.resolve("/L");
    const imageChanges: Array<string | null> = [];
    const dispose = reaction(
      () => container.locationsImage,
      (value) => imageChanges.push(value),
    );

    await container.fetchAdditionalInfo();
    dispose();

    expect(imageChanges).toEqual([]);
    expect(container.locationsImage).toBe(blobUrlOf("/L"));
  });

  test("clears the locations image when the link changes", async () => {
    const container = makeMockContainer({ cType: "IMAGE" });
    server.record = imageContainer([locationsImage("/L")]);
    await container.fetchAdditionalInfo();
    await images.resolve("/L");

    server.record = imageContainer([locationsImage("/L2")]);
    await container.fetchAdditionalInfo();

    expect(container.locationsImage).toBeNull();
    await images.resolve("/L2");
    expect(container.locationsImage).toBe(blobUrlOf("/L2"));
  });

  test("an IMAGE container without a locations image link is not left loading", async () => {
    const container = makeMockContainer({ cType: "IMAGE" });
    server.record = imageContainer([]);

    await container.fetchAdditionalInfo();

    expect(container.locationsImage).toBeNull();
    expect(container.locationsImageLoading).toBe(false);
  });
});
