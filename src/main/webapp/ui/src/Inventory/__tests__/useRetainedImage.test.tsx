import { render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import RsSet from "@/util/set";
import {
  installImageStore,
  resetImageMocks,
  server,
} from "../../stores/models/__tests__/InventoryBaseRecord/imageMocking";
import { makeMockSample, sampleAttrs } from "../../stores/models/__tests__/SampleModel/mocking";
import type InventoryBaseRecord from "../../stores/models/InventoryBaseRecord";
import { MixedInventoryBaseRecordCollection } from "../../stores/models/InventoryBaseRecordCollection";
import type SampleModel from "../../stores/models/SampleModel";
import { fakeObjectUrls, imageServer } from "../../stores/stores/__tests__/imageStoreTesting";
import ImageStore from "../../stores/stores/ImageStore";
import type { RootStore } from "../../stores/stores/RootStore";
import { useRetainedImage, useRetainedImages } from "../useRetainedImage";

vi.mock("../../common/InvApiService", async () => ({
  default: (await import("../../stores/models/__tests__/InventoryBaseRecord/imageMocking")).api,
}));
vi.mock("../../stores/stores/getRootStore", async () => {
  const { mockRootStore } = await import("../../stores/models/__tests__/InventoryBaseRecord/imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../stores/stores/SearchStore", () => ({ default: class {} })); // break import cycle

function Shows({ record, fetch }: { record: InventoryBaseRecord; fetch?: boolean }) {
  useRetainedImage(record, "image", { fetch });
  return null;
}

function ShowsAll({ records }: { records: Iterable<InventoryBaseRecord> }) {
  useRetainedImages(records, "image");
  return null;
}

describe("useRetainedImage", () => {
  let urls: ReturnType<typeof fakeObjectUrls>;
  let images: ReturnType<typeof imageServer>;
  let store: ImageStore;

  beforeEach(() => {
    resetImageMocks();
    urls = fakeObjectUrls();
    images = imageServer();
    store = new ImageStore({} as RootStore);
    store.maxFullImageBytes = 10;
    installImageStore(store);
  });
  afterEach(() => {
    vi.restoreAllMocks();
  });

  /** A saved sample whose image was downloaded, then evicted because nothing showed it. */
  async function evictedSample(id: number, link: string): Promise<SampleModel> {
    server.record = sampleAttrs({ id, globalId: `SA${id}`, _links: [{ link, rel: "image" }] });
    const sample = makeMockSample({ id, globalId: `SA${id}` });
    await sample.fetchAdditionalInfo();
    await vi.waitFor(() => expect(images.gets(link)).toBe(1));
    await vi.waitFor(() => expect(sample.imageLoading).toBe(false));
    return sample;
  }

  test("pins the image while mounted and releases it on unmount", async () => {
    images.serve("/images/a", 40);
    const sample = await evictedSample(1, "/images/a");
    expect(sample.image).toBeNull();

    const { unmount } = render(<Shows record={sample} />);
    await vi.waitFor(() => expect(sample.image).not.toBeNull());
    const shown = sample.image;
    store.trim();
    expect(urls.decodes(shown)).toBe(true);

    unmount();

    expect(urls.decodes(shown)).toBe(false);
    expect(sample.image).toBeNull();
  });

  test("a failed refetch is logged and leaves the image empty; a remount retries", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    images.serve("/images/a", 40);
    const sample = await evictedSample(1, "/images/a");
    images.refuse("/images/a");

    const first = render(<Shows record={sample} />);
    await vi.waitFor(() => expect(warn).toHaveBeenCalledWith(expect.stringContaining("SA1"), expect.anything()));
    expect(sample.image).toBeNull();
    first.unmount();

    images.serve("/images/a", 40);
    render(<Shows record={sample} />);

    await vi.waitFor(() => expect(urls.decodes(sample.image)).toBe(true));
  });

  test("pin-only starts no request", async () => {
    images.serve("/images/a", 40);
    const sample = await evictedSample(1, "/images/a");

    render(<Shows record={sample} fetch={false} />);
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(images.gets("/images/a")).toBe(1);
    expect(sample.image).toBeNull();
  });

  test("a batch form keeps every record's image through a trim", async () => {
    images.serve("/images/a", 40);
    images.serve("/images/b", 40);
    const first = await evictedSample(1, "/images/a");
    const second = await evictedSample(2, "/images/b");
    const collection = new MixedInventoryBaseRecordCollection(new RsSet<InventoryBaseRecord>([first, second]));

    render(<ShowsAll records={collection.records} />);
    await vi.waitFor(() => expect(first.image && second.image).toBeTruthy());
    const label = collection.noValueLabel.image;
    const preview = collection.fieldValues.image;
    store.trim();

    expect(urls.decodes(first.image)).toBe(true);
    expect(urls.decodes(second.image)).toBe(true);
    expect(collection.noValueLabel.image).toBe(label);
    expect(collection.fieldValues.image).toBe(preview);
  });
});
