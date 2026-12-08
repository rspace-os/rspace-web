import { runInAction } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import AlwaysNewFactory from "../../Factory/AlwaysNewFactory";
import { makeMockSample, sampleAttrs } from "../SampleModel/mocking";
import { blobUrlOf, images, resetImageMocks, scalings, server } from "./imageMocking";

vi.mock("../../../../common/InvApiService", async () => ({ default: (await import("./imageMocking")).api }));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("./imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../../../util/images", async () => ({ capImageAt1MB: (await import("./imageMocking")).capImageAt1MB }));

const image = (link: string) => ({ link, rel: "image" });
const thumbnail = (link: string) => ({ link, rel: "thumbnail" });

async function openSample(links: Array<{ link: string; rel: string }>) {
  server.record = sampleAttrs({ _links: links });
  const sample = makeMockSample();
  await sample.fetchAdditionalInfo();
  return sample;
}

async function refresh(sample: ReturnType<typeof makeMockSample>, links: Array<{ link: string; rel: string }>) {
  server.record = sampleAttrs({ _links: links });
  await sample.fetchAdditionalInfo();
}

describe("InventoryBaseRecord image ownership", () => {
  beforeEach(() => {
    resetImageMocks();
    vi.spyOn(console, "warn").mockImplementation(() => undefined);
  });
  afterEach(() => {
    vi.restoreAllMocks();
  });

  test("overlapping image requests apply only the latest link", async () => {
    const sample = await openSample([image("/A")]);
    await refresh(sample, [image("/B")]);
    expect(sample.imageLoading).toBe(true);

    await images.resolve("/B");
    expect(sample.image).toBe(blobUrlOf("/B"));
    expect(sample.imageLoading).toBe(false);

    await images.resolve("/A");
    expect(sample.image).toBe(blobUrlOf("/B"));
  });

  test("a superseded request settling first is not applied and does not clear the loading flag", async () => {
    const sample = await openSample([image("/A")]);
    await refresh(sample, [image("/B")]);

    await images.resolve("/A");
    expect(sample.image).toBeNull();
    expect(sample.imageLoading).toBe(true);

    await images.resolve("/B");
    expect(sample.image).toBe(blobUrlOf("/B"));
    expect(sample.imageLoading).toBe(false);
  });

  test("a removed link clears the old image", async () => {
    const sample = await openSample([image("/A")]);
    await images.resolve("/A");
    expect(sample.image).toBe(blobUrlOf("/A"));

    await refresh(sample, []);

    expect(sample.image).toBeNull();
    expect(sample.imageLoading).toBe(false);
  });

  test("direct population with a changed link clears the image", async () => {
    const sample = await openSample([image("/A")]);
    await images.resolve("/A");

    sample.populateFromJson(new AlwaysNewFactory(), sampleAttrs({ _links: [image("/B")] }), {});

    expect(sample.image).toBeNull();
    expect(images.networkRequests("/B")).toBe(0);
  });

  test("A displayed, replaced by B that fails, does not keep A", async () => {
    const sample = await openSample([image("/A"), thumbnail("/tA")]);
    await images.resolve("/A");
    await images.resolve("/tA");
    expect(sample.fieldValues.image).toBe(blobUrlOf("/A"));

    await refresh(sample, [image("/B"), thumbnail("/tB")]);
    await images.reject("/B");
    await images.reject("/tB");

    expect(sample.image).toBeNull();
    expect(sample.thumbnail).toBeNull();
    expect(sample.fieldValues.image).toBeNull();
    expect(sample.imageLoading).toBe(false);
  });

  test("a user upload during a download is kept", async () => {
    const sample = await openSample([image("/A")]);
    runInAction(() => {
      sample.editing = true;
      sample.lastEditInput = new Date();
    });

    const upload = sample.setImage("image")({ dataURL: "data:raw", file: new Blob() });
    scalings[0].resolve("data:B");
    await upload;
    await images.resolve("/A");

    expect(sample.image).toBe("data:B");
    expect(sample.newBase64Image).toBe("data:B");
    expect(sample.imageLoading).toBe(false);
  });
});
