import { reaction, runInAction } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import type { FullImage } from "../../../definitions/InventoryRecord";
import { fakeObjectUrls, imageServer } from "../../../stores/__tests__/imageStoreTesting";
import ImageStore from "../../../stores/ImageStore";
import type { RootStore } from "../../../stores/RootStore";
import AlwaysNewFactory from "../../Factory/AlwaysNewFactory";
import type SampleModel from "../../SampleModel";
import Search from "../../Search";
import { makeMockInstrument } from "../InstrumentModel/mocking";
import { instrumentTemplateAttrs, makeMockInstrumentTemplate } from "../InstrumentTemplateModel/mocking";
import { makeMockSample, sampleAttrs } from "../SampleModel/mocking";
import { flush, installImageStore, postedBodies, resetImageMocks, scalings, server } from "./imageMocking";

vi.mock("../../../../common/InvApiService", async () => ({ default: (await import("./imageMocking")).api }));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("./imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../../../util/images", async () => ({ capImageAt1MB: (await import("./imageMocking")).capImageAt1MB }));
vi.mock("../../../stores/SearchStore", () => ({ default: class {} })); // break import cycle

const image = (link: string) => ({ link, rel: "image" });

/*
 * Copies under eviction pressure: the byte limit is below every image, so any
 * image that is not leased or vetoed is evicted as soon as anything trims.
 */
describe("Copying a full image from the bounded ImageStore", () => {
  let urls: ReturnType<typeof fakeObjectUrls>;
  let images: ReturnType<typeof imageServer>;
  let store: ImageStore;
  let restoreConsole: () => void;

  beforeEach(() => {
    resetImageMocks();
    urls = fakeObjectUrls();
    images = imageServer();
    store = new ImageStore({} as RootStore);
    store.maxFullImageBytes = 10;
    installImageStore(store);
    acquired = [];
    const acquire = store.acquireImage.bind(store);
    vi.spyOn(store, "acquireImage").mockImplementation((url) => {
      acquired.push(url);
      return acquire(url);
    });
    restoreConsole = silenceConsole(["error", "warn"], ["Could not create", "Could not load"]);
  });
  afterEach(() => {
    restoreConsole();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  async function openSample(link: string): Promise<SampleModel> {
    server.record = sampleAttrs({ _links: [image(link)] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    return sample;
  }

  async function refresh(sample: SampleModel, links: Array<{ link: string; rel: string }>): Promise<void> {
    server.record = sampleAttrs({ _links: links });
    await sample.fetchAdditionalInfo();
  }

  /** Waits until the record's request and the copy both hold or await a lease on url. */
  const copyHasJoined = (url: string) =>
    vi.waitFor(() => expect(acquired.filter((u) => u === url).length).toBeGreaterThanOrEqual(2));
  let acquired: Array<string>;

  /** What the copy saw inside fn, while its lease was held. */
  type Seen = { kind: FullImage["kind"]; bytes?: number; decodes?: boolean; dataUrl?: string };
  const copy = (sample: SampleModel): Promise<Seen> =>
    sample.withFullImage<Seen>((img) => {
      store.trim();
      if (img.kind === "image")
        return Promise.resolve({ kind: img.kind, bytes: urls.sizeOf(img.blobUrl), decodes: urls.decodes(img.blobUrl) });
      if (img.kind === "upload") return Promise.resolve({ kind: img.kind, dataUrl: img.dataUrl });
      return Promise.resolve({ kind: img.kind });
    });

  test("link A removed during the copy copies no image", async () => {
    const sample = await openSample("/images/a");
    const copied = copy(sample);
    await refresh(sample, []);
    await images.respond("/images/a", 41);
    store.trim();

    await expect(copied).resolves.toEqual({ kind: "absent" });
  });

  test("link A replaced by B during the copy copies B", async () => {
    const sample = await openSample("/images/a");
    const copied = copy(sample);
    await refresh(sample, [image("/images/b")]);
    await images.respond("/images/a", 41);
    store.trim();
    await copyHasJoined("/images/b");
    await images.respond("/images/b", 42);

    await expect(copied).resolves.toEqual({ kind: "image", bytes: 42, decodes: true });
  });

  test.each([
    ["A settles first", ["respond", "fail"]],
    ["B fails first", ["fail", "respond"]],
  ])("link A replaced by a failing B stops the copy: %s", async (_, order) => {
    const sample = await openSample("/images/a");
    const copied = copy(sample).then(
      () => "copied",
      () => "rejected",
    );
    await refresh(sample, [image("/images/b")]);
    for (const step of order) {
      if (step === "respond") {
        await images.respond("/images/a", 41);
        if (order[0] === "respond") await copyHasJoined("/images/b");
      } else {
        await images.fail("/images/b");
        await vi.waitFor(() => expect(sample.imageLoading).toBe(false));
      }
      store.trim();
    }

    expect(await copied).toBe("rejected");
    expect(images.gets("/images/b")).toBe(1);
  });

  test("an upload while A is pending is copied", async () => {
    const sample = await openSample("/images/a");
    runInAction(() => {
      sample.editing = true;
      sample.lastEditInput = new Date();
    });
    const copied = copy(sample);
    const upload = sample.setImage("image")({ dataURL: "data:raw", file: new Blob() });
    scalings[0].resolve("data:B");
    await upload;
    await images.respond("/images/a", 41);

    await expect(copied).resolves.toEqual({ kind: "upload", dataUrl: "data:B" });
  });

  test("an image that failed on open is retried", async () => {
    const sample = await openSample("/images/a");
    await images.fail("/images/a");
    await flush();

    const copied = copy(sample);
    await images.respond("/images/a", 41);

    await expect(copied).resolves.toEqual({ kind: "image", bytes: 41, decodes: true });
    expect(images.gets("/images/a")).toBe(2);
  });

  test("request A fails and a same-URL retry registers before the copy resumes: the copy uses the retry", async () => {
    const sample = await openSample("/images/a");
    const copied = copy(sample);
    let retried = false;
    const dispose = reaction(
      () => sample.imageLoading,
      (loading) => {
        if (!loading && !retried) {
          retried = true;
          sample.loadImageInBackground("image");
        }
      },
    );
    await images.fail("/images/a");
    await vi.waitFor(() => expect(retried).toBe(true));
    await images.respond("/images/a", 41);
    dispose();

    await expect(copied).resolves.toEqual({ kind: "image", bytes: 41, decodes: true });
  });

  test("two records share a link: a copy that leases the other record's retry still fails with its own request", async () => {
    const first = await openSample("/images/a");
    const second = await openSample("/images/a");
    await vi.waitFor(() => expect(images.gets("/images/a")).toBe(1));
    let copied: Promise<string> | undefined;
    const dispose = reaction(
      () => first.imageLoading,
      (loading) => {
        if (loading || copied) return;
        // The first record retries before the second has applied the shared failure.
        first.loadImageInBackground("image");
        copied = copy(second).then(
          () => "copied",
          () => "rejected",
        );
      },
    );
    await images.fail("/images/a");
    await vi.waitFor(() => expect(copied).toBeDefined());
    dispose();
    await images.respond("/images/a", 41);

    expect(await copied).toBe("rejected");
    await vi.waitFor(() => expect(first.imageLoading).toBe(false));
    store.trim();
    expect(urls.liveCount()).toBe(0);
  });

  test("an image larger than the limit pending when the copy starts: one GET, it decodes in fn", async () => {
    const sample = await openSample("/images/a");
    const copied = copy(sample);
    await images.respond("/images/a", 400);

    await expect(copied).resolves.toEqual({ kind: "image", bytes: 400, decodes: true });
    expect(images.gets("/images/a")).toBe(1);
  });

  test("the leased image survives eviction pressure during fn", async () => {
    images.serve("/images/a", 41);
    const sample = await openSample("/images/a");
    await vi.waitFor(() => expect(sample.imageLoading).toBe(false));

    const seen = await sample.withFullImage(async (img) => {
      if (img.kind !== "image") throw new Error("expected an image");
      await flush();
      store.trim();
      return urls.decodes(img.blobUrl);
    });

    expect(seen).toBe(true);
  });

  test("sample template creation after eviction sends the image", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn((url: string) =>
        urls.decodes(url)
          ? Promise.resolve({ blob: () => Promise.resolve(new Blob([url], { type: "text/plain" })) })
          : Promise.reject(new TypeError("ERR_FILE_NOT_FOUND")),
      ),
    );
    images.serve("/images/a", 41);
    const sample = await openSample("/images/a");
    await vi.waitFor(() => expect(images.gets("/images/a")).toBe(1));
    await flush();
    expect(sample.image).toBeNull();

    await new Search({ factory: new AlwaysNewFactory() })
      .createTemplateFromSample("T", sample, new Set())
      .catch(() => undefined);

    expect(postedBodies("sampleTemplates")[0].newBase64Image).toMatch(/^data:text\/plain;base64,/);
    expect(images.gets("/images/a")).toBe(2);
  });

  test("an instrument copying from a template whose image was evicted keeps the image", async () => {
    images.serve("/images/t", 41);
    const attrs = instrumentTemplateAttrs({ id: 7, _links: [image("/images/t")] });
    server.record = attrs;
    const template = makeMockInstrumentTemplate(attrs);
    await template.fetchAdditionalInfo();
    await vi.waitFor(() => expect(images.gets("/images/t")).toBe(1));
    await flush();
    expect(template.image).toBeNull();
    const instrument = makeMockInstrument({ id: null, globalId: null, name: "" });

    await instrument.setTemplate(template);
    store.trim();

    expect(urls.decodes(instrument.image)).toBe(true);
    expect(urls.sizeOf(instrument.image ?? "")).toBe(41);
  });
});
