import { runInAction } from "mobx";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { fakeObjectUrls, imageServer } from "../../../stores/__tests__/imageStoreTesting";
import ImageStore from "../../../stores/ImageStore";
import type { RootStore } from "../../../stores/RootStore";
import type InstrumentTemplateModel from "../../InstrumentTemplateModel";
import { instrumentTemplateAttrs, makeMockInstrumentTemplate } from "../InstrumentTemplateModel/mocking";
import {
  blobUrlOf,
  flush,
  images,
  installImageStore,
  resetImageMocks,
  server,
} from "../InventoryBaseRecord/imageMocking";
import { instrumentAttrs, makeMockInstrument } from "./mocking";

vi.mock("../../../../common/InvApiService", async () => ({
  default: (await import("../InventoryBaseRecord/imageMocking")).api,
}));
vi.mock("../../../stores/getRootStore", async () => {
  const { mockRootStore } = await import("../InventoryBaseRecord/imageMocking");
  return { default: () => mockRootStore };
});

const image = (link: string) => ({ link, rel: "image" });

function templateWithImage(link: string | null): InstrumentTemplateModel {
  const attrs = instrumentTemplateAttrs({ id: 7, _links: link ? [image(link)] : [] });
  server.record = attrs;
  return makeMockInstrumentTemplate(attrs);
}

const unsavedInstrument = () => makeMockInstrument({ id: null, globalId: null, name: "" });

describe("InstrumentModel.setTemplate copies the template's full image", () => {
  beforeEach(() => {
    resetImageMocks();
  });
  afterEach(() => {
    vi.restoreAllMocks();
  });

  test("an image", async () => {
    const template = templateWithImage("/TI");
    const instrument = unsavedInstrument();
    const chosen = instrument.setTemplate(template);
    await flush();
    await images.resolve("/TI");
    await chosen;

    expect(instrument.image).toBe(blobUrlOf("/TI"));
    expect(instrument.newBase64Image).toBeNull();
  });

  test("an upload", async () => {
    const template = templateWithImage("/TI");
    vi.spyOn(template, "fetchAdditionalInfo").mockResolvedValue(undefined);
    runInAction(() => {
      template.newBase64Image = "data:T";
    });
    const instrument = unsavedInstrument();

    await instrument.setTemplate(template);

    expect(instrument.image).toBe("data:T");
    expect(instrument.newBase64Image).toBe("data:T");
  });

  test("no image", async () => {
    const template = templateWithImage(null);
    const instrument = unsavedInstrument();

    await instrument.setTemplate(template);

    expect(instrument.image).toBeNull();
    expect(instrument.newBase64Image).toBeNull();
  });

  test("a failed template image rejects and leaves the instrument unchanged", async () => {
    const restoreConsole = silenceConsole(["warn"], ["Could not load"]);
    try {
      const template = templateWithImage("/TI");
      const instrument = unsavedInstrument();
      const chosen = instrument.setTemplate(template).then(
        () => "resolved",
        () => "rejected",
      );
      await flush();
      await images.reject("/TI");

      expect(await chosen).toBe("rejected");
      expect(instrument.template).toBeNull();
      expect(instrument.templateId).toBeNull();
      expect(instrument.name).toBe("");
      expect(instrument.image).toBeNull();
    } finally {
      restoreConsole();
    }
  });

  test("an edit that ends while the template image loads keeps none of the template", async () => {
    server.record = instrumentAttrs();
    const instrument = makeMockInstrument();
    await instrument.setEditing(true);
    const template = templateWithImage("/TI");

    const chosen = instrument.setTemplate(template);
    await flush();
    server.record = instrumentAttrs();
    await instrument.setEditing(false, false);
    await images.resolve("/TI");
    await chosen;

    expect(instrument.template).toBeNull();
    expect(instrument.templateId).toBeNull();
  });

  test("a draft cancelled while the template image is pending keeps nothing and holds nothing", async () => {
    const urls = fakeObjectUrls();
    const network = imageServer();
    const store = new ImageStore({} as RootStore);
    store.maxFullImageBytes = 10;
    installImageStore(store);
    const attachBlobUrl = vi.spyOn(store, "attachBlobUrl");
    const template = makeMockInstrumentTemplate(instrumentTemplateAttrs({ id: 7, _links: [image("/images/t")] }));
    vi.spyOn(template, "fetchAdditionalInfo").mockResolvedValue(undefined);
    const instrument = unsavedInstrument();

    const chosen = instrument.setTemplate(template);
    await flush();
    await instrument.setEditing(false, false);
    await network.respond("/images/t", 41);
    await chosen;

    expect(instrument.template).toBeNull();
    expect(instrument.image).toBeNull();
    expect(attachBlobUrl).not.toHaveBeenCalled();
    expect(urls.liveCount()).toBe(0);
  });
});
