import { reaction, runInAction } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { fakeObjectUrls, imageServer } from "../../../stores/__tests__/imageStoreTesting";
import ImageStore from "../../../stores/ImageStore";
import type { RootStore } from "../../../stores/RootStore";
import type SampleModel from "../../SampleModel";
import { containerAttrs, makeMockContainer } from "../ContainerModel/mocking";
import { makeMockSample, sampleAttrs } from "../SampleModel/mocking";
import { api, flush, installImageStore, mockRootStore, resetImageMocks, response, server } from "./imageMocking";

vi.mock("../../../../common/InvApiService", async () => ({ default: (await import("./imageMocking")).api }));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("./imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../../../util/images", async () => ({ capImageAt1MB: (await import("./imageMocking")).capImageAt1MB }));
vi.mock("../../../stores/SearchStore", () => ({ default: class {} })); // break import cycle

const image = (link: string) => ({ link, rel: "image" });
const locationsImage = (link: string) => ({ link, rel: "locationsImage" });

describe("Evicting full images from records", () => {
  let urls: ReturnType<typeof fakeObjectUrls>;
  let images: ReturnType<typeof imageServer>;
  let store: ImageStore;

  beforeEach(() => {
    resetImageMocks();
    urls = fakeObjectUrls();
    images = imageServer();
    store = new ImageStore({} as RootStore);
    store.maxFullImageBytes = 100;
    installImageStore(store);
  });
  afterEach(() => {
    vi.restoreAllMocks();
  });

  async function openSample(id: number, link: string, bytes = 60): Promise<SampleModel> {
    images.serve(link, bytes);
    server.record = sampleAttrs({ id, globalId: `SA${id}`, _links: [image(link)] });
    const sample = makeMockSample({ id, globalId: `SA${id}` });
    await sample.fetchAdditionalInfo();
    await vi.waitFor(() => expect(sample.imageLoading).toBe(false));
    return sample;
  }

  /** An unsaved record showing a blob it took from elsewhere, as a template copy does. */
  async function draftWithImage(link: string): Promise<SampleModel> {
    images.serve(link, 400);
    const draft = makeMockSample({ id: null, globalId: null });
    const lease = await store.acquireImage(link);
    runInAction(() => {
      draft.image = lease.blobUrl;
    });
    lease.attach(draft, "image");
    lease.release();
    return draft;
  }

  test("eviction nulls the image of the record that still holds that URL", async () => {
    const first = await openSample(1, "/images/a");
    const shown = first.image;
    expect(urls.decodes(shown)).toBe(true);

    await openSample(2, "/images/b");

    expect(urls.decodes(shown)).toBe(false);
    expect(first.image).toBeNull();
  });

  test("pinning a cached image again makes it the most recently used", async () => {
    const a = await openSample(1, "/images/a", 40);
    const b = await openSample(2, "/images/b", 40);
    const shownB = b.image;
    a.retainImage("image")();

    await openSample(3, "/images/c", 40);

    expect(urls.decodes(a.image)).toBe(true);
    expect(urls.decodes(shownB)).toBe(false);
  });

  test("a record no longer holding the evicted URL is left alone", async () => {
    const sample = await openSample(1, "/images/a");
    const shown = sample.image;
    runInAction(() => {
      sample.image = "data:upload";
    });

    sample.releaseEvictedImage("image", shown ?? "");

    expect(sample.image).toBe("data:upload");
  });

  describe("canEvictImage vetoes the URL a record shows", () => {
    test.each<[string, (sample: SampleModel) => unknown]>([
      ["while pinned", (sample) => sample.retainImage("image")],
      [
        "while editing",
        (sample) =>
          runInAction(() => {
            sample.editing = true;
          }),
      ],
      [
        "with a pending upload",
        (sample) =>
          runInAction(() => {
            sample.newBase64Image = "data:upload";
          }),
      ],
    ])("%s", async (_, veto) => {
      const sample = await openSample(1, "/images/a", 40);
      const shown = sample.image ?? "";
      expect(sample.canEvictImage("image", shown)).toBe(true);

      veto(sample);

      expect(sample.canEvictImage("image", shown)).toBe(false);
      expect(sample.canEvictImage("image", "blob:other")).toBe(true);
    });

    test("while unsaved", async () => {
      const draft = await draftWithImage("/images/a");

      expect(urls.decodes(draft.image)).toBe(true);
      expect(draft.canEvictImage("image", draft.image ?? "")).toBe(false);
    });
  });

  test("unpinning with no later request trims", async () => {
    images.serve("/images/a", 400);
    server.record = sampleAttrs({ _links: [image("/images/a")] });
    const sample = makeMockSample();
    const release = sample.retainImage("image");
    await sample.fetchAdditionalInfo();
    await vi.waitFor(() => expect(sample.image).not.toBeNull());
    const shown = sample.image;

    release();
    release();

    expect(urls.decodes(shown)).toBe(false);
    expect(sample.image).toBeNull();
  });

  test("ending an edit trims", async () => {
    images.serve("/images/a", 400);
    server.record = sampleAttrs({ _links: [image("/images/a")] });
    const sample = makeMockSample();
    const release = sample.retainImage("image");
    await sample.fetchAdditionalInfo();
    await vi.waitFor(() => expect(sample.image).not.toBeNull());
    await sample.setEditing(true);
    release();
    const shown = sample.image;
    expect(urls.decodes(shown)).toBe(true);

    await sample.setEditing(false, false);

    expect(urls.decodes(shown)).toBe(false);
  });

  test("ensureImage refetches an evicted image, loading until it settles", async () => {
    const sample = await openSample(1, "/images/a");
    await openSample(2, "/images/b");
    expect(sample.image).toBeNull();
    const release = sample.retainImage("image");

    const ensured = sample.ensureImage("image");
    expect(sample.imageLoading).toBe(true);
    await ensured;

    expect(sample.imageLoading).toBe(false);
    expect(urls.decodes(sample.image)).toBe(true);
    expect(images.gets("/images/a")).toBe(2);
    release();
  });

  test("ensureImage rejects when the refetch fails", async () => {
    const sample = await openSample(1, "/images/a");
    await openSample(2, "/images/b");
    images.refuse("/images/a");

    await expect(sample.ensureImage("image")).rejects.toThrow();

    expect(sample.image).toBeNull();
    expect(sample.imageLoading).toBe(false);
  });

  test("ensureImage raises locationsImageLoading for a container's locations image", async () => {
    images.serve("/images/l", 60);
    images.serve("/images/b", 60);
    server.record = containerAttrs({ cType: "IMAGE", _links: [locationsImage("/images/l")] });
    const container = makeMockContainer({ cType: "IMAGE" });
    await container.fetchAdditionalInfo();
    await vi.waitFor(() => expect(container.locationsImage).not.toBeNull());
    await openSample(2, "/images/b");
    expect(container.locationsImage).toBeNull();

    const ensured = container.ensureImage("locationsImage");
    expect(container.locationsImageLoading).toBe(true);
    await ensured;

    expect(container.locationsImageLoading).toBe(false);
    expect(urls.decodes(container.locationsImage)).toBe(true);
  });

  test("a save with an unchanged link never raises imageLoading", async () => {
    const sample = await openSample(1, "/images/a", 40);
    await sample.setEditing(true);
    const seen: Array<boolean> = [];
    const dispose = reaction(
      () => sample.imageLoading,
      (loading) => seen.push(loading),
    );
    api.update.mockResolvedValue(response(server.record));

    await sample.update();
    await flush();
    dispose();

    expect(seen).not.toContain(true);
  });

  test("fetchImage resolves to undefined", async () => {
    images.serve("/images/a", 40);
    server.record = sampleAttrs({ _links: [image("/images/a")] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();

    await expect(sample.fetchImage("image")).resolves.toBeUndefined();
  });

  test("cancelling a draft releases its image", async () => {
    const draft = await draftWithImage("/images/a");
    const shown = draft.image;

    await draft.setEditing(false, false);

    expect(draft.image).toBeNull();
    expect(urls.decodes(shown)).toBe(false);
  });

  test("a successful create activates the saved record and releases the draft's image", async () => {
    const draft = await draftWithImage("/images/a");
    const shown = draft.image;
    const created = response({ ...sampleAttrs({ id: 9, globalId: "SA9" }), attachments: [] });
    api.post.mockResolvedValueOnce(created as unknown as Awaited<ReturnType<typeof api.post>>);

    await draft.create();

    expect(api.post).toHaveBeenCalledWith("samples?", expect.anything(), expect.anything());
    expect(mockRootStore.searchStore.search.setActiveResult).toHaveBeenCalledWith(
      expect.objectContaining({ globalId: "SA9" }),
    );
    expect(draft.image).toBeNull();
    expect(urls.decodes(shown)).toBe(false);
  });

  test("a link changed while the old image downloads releases the old image once it arrives", async () => {
    server.record = sampleAttrs({ _links: [image("/images/a")] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    const release = sample.retainImage("image");
    images.serve("/images/b", 40);
    server.record = sampleAttrs({ _links: [image("/images/b")] });
    await sample.fetchAdditionalInfo();
    await vi.waitFor(() => expect(urls.sizeOf(sample.image ?? "")).toBe(40));

    await images.respond("/images/a", 400);
    await flush();

    expect(urls.liveCount()).toBe(1);
    expect(urls.sizeOf(sample.image ?? "")).toBe(40);
    release();
  });
});
