import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import type ContainerModel from "../../ContainerModel";
import AlwaysNewFactory from "../../Factory/AlwaysNewFactory";
import type InventoryBaseRecord from "../../InventoryBaseRecord";
import type SampleModel from "../../SampleModel";
import Search from "../../Search";
import { containerAttrs, makeMockContainer } from "../ContainerModel/mocking";
import { makeMockSample, sampleAttrs } from "../SampleModel/mocking";
import {
  api,
  base64Of,
  blobUrlOf,
  flush,
  images,
  mockRootStore,
  postedBodies,
  resetImageMocks,
  response,
  scalings,
  server,
  stubBlobFetch,
} from "./imageMocking";

vi.mock("../../../../common/InvApiService", async () => ({ default: (await import("./imageMocking")).api }));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("./imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../../../util/images", async () => ({ capImageAt1MB: (await import("./imageMocking")).capImageAt1MB }));
vi.mock("../../../stores/SearchStore", () => ({ default: class {} })); // break import cycle

const image = (link: string) => ({ link, rel: "image" });
const locationsImage = (link: string) => ({ link, rel: "locationsImage" });

async function savedSample(link = "/A"): Promise<SampleModel> {
  server.record = sampleAttrs({ _links: [image(link)] });
  const sample = makeMockSample();
  await sample.fetchAdditionalInfo();
  await images.resolve(link);
  return sample;
}

async function savedImageContainer(link: string | null = "/L"): Promise<ContainerModel> {
  server.record = containerAttrs({ cType: "IMAGE", _links: link ? [locationsImage(link)] : [] });
  const container = makeMockContainer({ cType: "IMAGE" });
  await container.fetchAdditionalInfo();
  if (link) await images.resolve(link);
  return container;
}

/** Starts an upload whose scaling finishes only when released. */
function startUpload(record: InventoryBaseRecord, name: "image" | "locationsImage") {
  const done = record.setImage(name)({ dataURL: "data:raw", file: new Blob() });
  const scaling = scalings[scalings.length - 1];
  return async (scaled = "data:B") => {
    scaling.resolve(scaled);
    await done;
  };
}

async function createTemplate(sample: SampleModel): Promise<void> {
  const restoreConsole = silenceConsole(["error"], ["Could not create template from sample."]);
  try {
    await new Search({ factory: new AlwaysNewFactory() })
      .createTemplateFromSample("T", sample, new Set())
      .catch(() => undefined);
  } finally {
    restoreConsole();
  }
}

describe("Upload lifetime", () => {
  beforeEach(() => {
    resetImageMocks();
    stubBlobFetch();
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  test("a cancelled upload is replaced by the server image", async () => {
    const sample = await savedSample();
    await sample.setEditing(true);
    await startUpload(sample, "image")();
    expect(sample.image).toBe("data:B");

    await sample.setEditing(false);
    await flush();

    expect(sample.image).toBe(blobUrlOf("/A"));
    expect(sample.newBase64Image).toBeNull();
  });

  test("a cancelled upload restores the saved image when the refresh fails", async () => {
    const restoreConsole = silenceConsole(["error"], ["Error fetching additional info"]);
    try {
      const sample = await savedSample();
      await sample.setEditing(true);
      await startUpload(sample, "image")();
      server.record = new Error("offline");

      await sample.setEditing(false).catch(() => undefined);
      await flush();

      expect(sample.newBase64Image).toBeNull();
      expect(sample.image).toBe(blobUrlOf("/A"));
      expect(images.networkRequests("/A")).toBe(1);
    } finally {
      restoreConsole();
    }
  });

  describe("leaving an edited record with an upload restores the saved image", () => {
    test("for a sample's image", async () => {
      const sample = await savedSample();
      await sample.setEditing(true);
      await startUpload(sample, "image")();

      await sample.setEditing(false, false);
      await flush();

      expect(sample.image).toBe(blobUrlOf("/A"));
      expect(sample.imageLoading).toBe(false);
    });

    test("for an image container's locations image", async () => {
      const container = await savedImageContainer();
      await container.setEditing(true);
      await startUpload(container, "locationsImage")();
      expect(container.locationsImage).toBe("data:B");

      await container.setEditing(false, false);
      await flush();

      expect(container.locationsImage).toBe(blobUrlOf("/L"));
      expect(container.locationsImageLoading).toBe(false);
      expect(container.newBase64LocationsImage).toBeNull();
    });
  });

  describe("a cancelled locations image upload", () => {
    test("is replaced by the saved locations image", async () => {
      const container = await savedImageContainer();
      await container.setEditing(true);
      await startUpload(container, "locationsImage")();

      await container.setEditing(false);
      await flush();

      expect(container.locationsImage).toBe(blobUrlOf("/L"));
      expect(container.newBase64LocationsImage).toBeNull();
    });

    test("is cleared when the container has no locations image", async () => {
      const container = await savedImageContainer(null);
      await container.setEditing(true);
      await startUpload(container, "locationsImage")();

      await container.setEditing(false);
      await flush();

      expect(container.locationsImage).toBeNull();
      expect(container.locationsImageLoading).toBe(false);
      expect(container.newBase64LocationsImage).toBeNull();
    });
  });

  describe("an upload that finishes scaling after Cancel is dropped", () => {
    test("for the preview image", async () => {
      const sample = await savedSample();
      await sample.setEditing(true);
      const release = startUpload(sample, "image");
      await sample.setEditing(false);
      await flush();

      await release();

      expect(sample.image).toBe(blobUrlOf("/A"));
      expect(sample.newBase64Image).toBeNull();
      await createTemplate(sample);
      expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe(base64Of("/A"));
    });

    test("for the locations image", async () => {
      const container = await savedImageContainer();
      await container.setEditing(true);
      const release = startUpload(container, "locationsImage");
      await container.setEditing(false);
      await flush();

      await release();

      expect(container.locationsImage).toBe(blobUrlOf("/L"));
      expect(container.newBase64LocationsImage).toBeNull();
    });
  });

  test("an upload from a cancelled edit is dropped in the next edit", async () => {
    const sample = await savedSample();
    await sample.setEditing(true);
    const release = startUpload(sample, "image");
    await sample.setEditing(false);
    await sample.setEditing(true);
    await flush();
    mockRootStore.uiStore.setDirty.mockClear();

    await release();

    expect(sample.image).toBe(blobUrlOf("/A"));
    expect(sample.newBase64Image).toBeNull();
    expect(mockRootStore.uiStore.setDirty).not.toHaveBeenCalled();
  });

  test("a batch image save clears the uploads", async () => {
    const editWithUpload = async (id: number, link: string) => {
      server.record = sampleAttrs({ id, globalId: `SA${id}`, _links: [image(link)] });
      const record = makeMockSample({ id, globalId: `SA${id}` });
      await record.fetchAdditionalInfo();
      await images.resolve(link);
      await record.setEditing(true);
      record.setFieldsDirty({ image: "data:B", newBase64Image: "data:B" });
      return record;
    };
    const first = await editWithUpload(1, "/A1");
    const second = await editWithUpload(2, "/A2");

    // what Search's batch save does with each saved record
    for (const [record, link] of [
      [first, "/B1"],
      [second, "/B2"],
    ] as const) {
      const saved = sampleAttrs({ id: record.id, globalId: record.globalId, _links: [image(link)] });
      record.populateFromJson(new AlwaysNewFactory(), saved, {});
      expect(record.newBase64Image).toBeNull();
      server.record = saved;
      await record.cancel();
      await images.resolve(link);
    }

    expect(first.newBase64Image).toBeNull();
    expect(second.newBase64Image).toBeNull();
    expect(first.image).toBe(blobUrlOf("/B1"));
    expect(second.image).toBe(blobUrlOf("/B2"));
  });

  test("after saving an upload, a later link change applies the new image", async () => {
    const sample = await savedSample();
    await sample.setEditing(true);
    await startUpload(sample, "image")();
    server.record = sampleAttrs({ _links: [image("/A2")] });
    api.update.mockResolvedValue(response(server.record));

    await sample.update();
    await images.resolve("/A2");
    expect(sample.image).toBe(blobUrlOf("/A2"));

    server.record = sampleAttrs({ _links: [image("/A3")] });
    await sample.fetchAdditionalInfo();
    await images.resolve("/A3");

    expect(sample.image).toBe(blobUrlOf("/A3"));
  });

  test("a failed save keeps the upload", async () => {
    const restoreConsole = silenceConsole(["error"], [/./]);
    try {
      const sample = await savedSample();
      await sample.setEditing(true);
      await startUpload(sample, "image")();
      api.update.mockRejectedValue(new Error("refused"));

      await sample.update().catch(() => undefined);

      expect(sample.newBase64Image).toBe("data:B");
    } finally {
      restoreConsole();
    }
  });

  test("upload B over saved A, Cancel, then Create template posts A", async () => {
    const sample = await savedSample();
    await sample.setEditing(true);
    await startUpload(sample, "image")();
    await sample.setEditing(false);
    await flush();

    await createTemplate(sample);

    expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe(base64Of("/A"));
  });
});
