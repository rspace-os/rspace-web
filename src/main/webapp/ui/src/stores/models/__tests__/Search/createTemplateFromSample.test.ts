import { runInAction } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import AlwaysNewFactory from "../../Factory/AlwaysNewFactory";
import type SampleModel from "../../SampleModel";
import Search from "../../Search";
import { instrumentAttrs, makeMockInstrument } from "../InstrumentModel/mocking";
import {
  base64Of,
  flush,
  images,
  mockRootStore,
  postedBodies,
  resetImageMocks,
  scalings,
  server,
  stubBlobFetch,
} from "../InventoryBaseRecord/imageMocking";
import { makeMockSample, sampleAttrs } from "../SampleModel/mocking";

vi.mock("../../../../common/InvApiService", async () => ({
  default: (await import("../InventoryBaseRecord/imageMocking")).api,
}));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("../InventoryBaseRecord/imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../../../util/images", async () => ({
  capImageAt1MB: (await import("../InventoryBaseRecord/imageMocking")).capImageAt1MB,
}));
vi.mock("../../../stores/SearchStore", () => ({ default: class {} })); // break import cycle

const image = (link: string) => ({ link, rel: "image" });
const thumbnail = (link: string) => ({ link, rel: "thumbnail" });

const search = () => new Search({ factory: new AlwaysNewFactory() });

/** Starts Create template; the returned promise settles once the copy has finished either way. */
function createTemplate(sample: SampleModel): Promise<unknown> {
  return search()
    .createTemplateFromSample("T", sample, new Set())
    .catch(() => undefined);
}

async function openSample(links: Array<{ link: string; rel: string }>): Promise<SampleModel> {
  server.record = sampleAttrs({ _links: links });
  const sample = makeMockSample();
  await sample.fetchAdditionalInfo();
  return sample;
}

async function refresh(sample: SampleModel, links: Array<{ link: string; rel: string }>): Promise<void> {
  server.record = sampleAttrs({ _links: links });
  await sample.fetchAdditionalInfo();
}

const errorAlerts = () =>
  mockRootStore.uiStore.addAlert.mock.calls.filter(([alert]) => (alert as { variant: string }).variant === "error");

describe("Copying a record's full image", () => {
  let restoreConsole: () => void;
  beforeEach(() => {
    resetImageMocks();
    stubBlobFetch();
    restoreConsole = silenceConsole(["error", "warn"], ["Could not create", "Could not load"]);
  });
  afterEach(() => {
    restoreConsole();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  describe("createTemplateFromSample", () => {
    test("copies the image although the thumbnail stalls", async () => {
      server.record = sampleAttrs({ _links: [image("/A"), thumbnail("/T")] });
      const created = createTemplate(makeMockSample());
      await flush();
      await images.resolve("/A");
      await created;

      expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe(base64Of("/A"));
    });

    test("a failed full image stops template creation", async () => {
      server.record = sampleAttrs({ _links: [image("/A")] });
      const created = createTemplate(makeMockSample());
      await flush();
      await images.reject("/A");
      await created;

      expect(postedBodies("sampleTemplates")).toHaveLength(0);
      expect(errorAlerts()).toHaveLength(1);
    });

    test("an image that failed on open is retried by Create template", async () => {
      const sample = await openSample([image("/A")]);
      await images.reject("/A");
      expect(sample.infoLoaded).toBe(true);

      const created = createTemplate(sample);
      await flush();
      await images.resolve("/A");
      await created;

      expect(images.networkRequests("/A")).toBe(2);
      expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe(base64Of("/A"));
    });

    test("link A removed during the copy posts no image", async () => {
      const sample = await openSample([image("/A")]);
      const created = createTemplate(sample);
      await refresh(sample, []);
      await images.resolve("/A");
      await created;

      expect(postedBodies("sampleTemplates")[0].newBase64Image).toBeNull();
    });

    test("link A replaced by B during the copy posts B", async () => {
      const sample = await openSample([image("/A")]);
      const created = createTemplate(sample);
      await refresh(sample, [image("/B")]);
      await images.resolve("/A");
      await images.resolve("/B");
      await created;

      expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe(base64Of("/B"));
    });

    test("link A replaced by a failing B stops the copy", async () => {
      const sample = await openSample([image("/A")]);
      const created = createTemplate(sample);
      await refresh(sample, [image("/B")]);
      await images.resolve("/A");
      await images.reject("/B");
      await created;

      expect(postedBodies("sampleTemplates")).toHaveLength(0);
      expect(errorAlerts()).toHaveLength(1);
    });

    test("B rejects before A settles: one B fetch, no POST", async () => {
      const sample = await openSample([image("/A")]);
      const created = createTemplate(sample);
      await refresh(sample, [image("/B")]);
      await images.reject("/B");
      await images.resolve("/A");
      await created;

      expect(images.networkRequests("/B")).toBe(1);
      expect(postedBodies("sampleTemplates")).toHaveLength(0);
      expect(errorAlerts()).toHaveLength(1);
    });

    test("a pending upload is copied", async () => {
      const sample = await openSample([image("/A")]);
      runInAction(() => {
        sample.editing = true;
        sample.lastEditInput = new Date();
      });
      const upload = sample.setImage("image")({ dataURL: "data:raw", file: new Blob() });
      scalings[0].resolve("data:B");
      await upload;

      await createTemplate(sample);

      expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe("data:B");
    });
  });

  describe("createInstrumentTemplateFromInstrument", () => {
    test("a failed full image stops template creation", async () => {
      server.record = instrumentAttrs({ _links: [image("/I")] });
      const instrument = makeMockInstrument();
      const created = search()
        .createInstrumentTemplateFromInstrument("T", instrument, new Set())
        .catch(() => undefined);
      await flush();
      await images.reject("/I");
      await created;

      expect(postedBodies("instrumentTemplates")).toHaveLength(0);
      expect(errorAlerts()).toHaveLength(1);
    });
  });
});
