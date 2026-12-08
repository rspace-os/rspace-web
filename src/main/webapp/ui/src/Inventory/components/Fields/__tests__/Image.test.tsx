import { ThemeProvider } from "@mui/material/styles";
import { render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import SearchContext from "../../../../stores/contexts/Search";
import type { Search as SearchInterface } from "../../../../stores/definitions/Search";
import {
  base64Of,
  blobUrlOf,
  flush,
  images,
  postedBodies,
  resetImageMocks,
  scalings,
  server,
  stubBlobFetch,
} from "../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking";
import { makeMockSample, sampleAttrs } from "../../../../stores/models/__tests__/SampleModel/mocking";
import AlwaysNewFactory from "../../../../stores/models/Factory/AlwaysNewFactory";
import { MixedInventoryBaseRecordCollection } from "../../../../stores/models/InventoryBaseRecordCollection";
import type SampleModel from "../../../../stores/models/SampleModel";
import Search from "../../../../stores/models/Search";
import materialTheme from "../../../../theme";
import RsSet from "../../../../util/set";
import Image from "../Image";

vi.mock("../../../../common/InvApiService", async () => ({
  default: (await import("../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking")).api,
}));
vi.mock("../../../../stores/stores/getRootStore", async () => {
  const { mockRootStore } = await import("../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking");
  return { default: () => mockRootStore };
});
vi.mock("../../../../util/images", async () => ({
  capImageAt1MB: (await import("../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking")).capImageAt1MB,
}));
vi.mock("../../../../stores/stores/SearchStore", () => ({ default: class {} })); // break import cycle

let storeImage: (image: { dataURL: string; file: Blob }) => void = () => {};
vi.mock("../../../../components/Inputs/ImageField", () => ({
  default: (props: { storeImage: typeof storeImage }) => {
    storeImage = props.storeImage;
    return null;
  },
}));

const searchContext = {
  search: { batchEditingRecords: null } as unknown as SearchInterface,
  differentSearchForSettingActiveResult: {} as SearchInterface,
};

async function editedSample(id: number, link: string): Promise<SampleModel> {
  server.record = sampleAttrs({ id, globalId: `SA${id}`, _links: [{ link, rel: "image" }] });
  const sample = makeMockSample({ id, globalId: `SA${id}` });
  await sample.fetchAdditionalInfo();
  await images.resolve(link);
  await sample.setEditing(true);
  return sample;
}

describe("Image field", () => {
  beforeEach(() => {
    resetImageMocks();
    stubBlobFetch();
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  test("an upload that finishes scaling while still editing is written", async () => {
    const sample = await editedSample(1, "/A");
    render(
      <SearchContext.Provider value={searchContext}>
        <Image fieldOwner={sample} alt="preview" />
      </SearchContext.Provider>,
    );
    storeImage({ dataURL: "data:raw", file: new Blob() });
    scalings[0].resolve("data:B");
    await flush();

    expect(sample.image).toBe("data:B");
    expect(sample.newBase64Image).toBe("data:B");
  });

  test("a batch upload that finishes scaling while still editing is written to every record", async () => {
    const first = await editedSample(1, "/A1");
    const second = await editedSample(2, "/A2");
    const collection = new MixedInventoryBaseRecordCollection(new RsSet([first, second]));
    collection.setFieldEditable("image", true);
    render(
      <ThemeProvider theme={materialTheme}>
        <SearchContext.Provider value={searchContext}>
          <Image fieldOwner={collection} alt="preview" />
        </SearchContext.Provider>
      </ThemeProvider>,
    );
    storeImage({ dataURL: "data:raw", file: new Blob() });
    scalings[0].resolve("data:B");
    await flush();

    for (const record of [first, second]) {
      expect(record.image).toBe("data:B");
      expect(record.newBase64Image).toBe("data:B");
    }
  });

  test("an upload that finishes scaling after Cancel is dropped", async () => {
    const sample = await editedSample(1, "/A");
    render(
      <SearchContext.Provider value={searchContext}>
        <Image fieldOwner={sample} alt="preview" />
      </SearchContext.Provider>,
    );
    storeImage({ dataURL: "data:raw", file: new Blob() });

    await sample.setEditing(false);
    await flush();
    scalings[0].resolve("data:B");
    await flush();

    expect(sample.image).toBe(blobUrlOf("/A"));
    expect(sample.newBase64Image).toBeNull();
    const restoreConsole = silenceConsole(["error"], ["Could not create template from sample."]);
    await new Search({ factory: new AlwaysNewFactory() })
      .createTemplateFromSample("T", sample, new Set())
      .catch(() => undefined);
    restoreConsole();
    expect(postedBodies("sampleTemplates")[0].newBase64Image).toBe(base64Of("/A"));
  });

  test("a batch upload released after batch Cancel writes nothing", async () => {
    const first = await editedSample(1, "/A1");
    const second = await editedSample(2, "/A2");
    const collection = new MixedInventoryBaseRecordCollection(new RsSet([first, second]));
    collection.setFieldEditable("image", true);
    render(
      <ThemeProvider theme={materialTheme}>
        <SearchContext.Provider value={searchContext}>
          <Image fieldOwner={collection} alt="preview" />
        </SearchContext.Provider>
      </ThemeProvider>,
    );
    storeImage({ dataURL: "data:raw", file: new Blob() });

    // what Search.cleanBatchEditing does
    for (const [record, link] of [
      [first, "/A1"],
      [second, "/A2"],
    ] as const) {
      server.record = sampleAttrs({ id: record.id, globalId: record.globalId, _links: [{ link, rel: "image" }] });
      await record.setEditing(false, true, true);
    }
    await flush();
    scalings[0].resolve("data:B");
    await flush();

    expect(first.image).toBe(blobUrlOf("/A1"));
    expect(second.image).toBe(blobUrlOf("/A2"));
    expect(first.newBase64Image).toBeNull();
    expect(second.newBase64Image).toBeNull();
  });
});
