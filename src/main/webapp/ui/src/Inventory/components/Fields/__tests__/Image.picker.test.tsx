import "@/__tests__/__mocks__/muiTransitions";
import "@/__tests__/__mocks__/imageCanvasMocks";
import { ThemeProvider } from "@mui/material/styles";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import SearchContext from "../../../../stores/contexts/Search";
import type { Search as SearchInterface } from "../../../../stores/definitions/Search";
import {
  blobUrlOf,
  flush,
  images,
  mockRootStore,
  resetImageMocks,
  scalings,
  server,
  stubBlobFetch,
} from "../../../../stores/models/__tests__/InventoryBaseRecord/imageMocking";
import { makeMockSample, sampleAttrs } from "../../../../stores/models/__tests__/SampleModel/mocking";
import { MixedInventoryBaseRecordCollection } from "../../../../stores/models/InventoryBaseRecordCollection";
import type SampleModel from "../../../../stores/models/SampleModel";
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

/** A FileReader whose read finishes only when the test says so. */
class HeldFileReader {
  static reads: Array<HeldFileReader> = [];
  result: string | null = null;
  error: Error | null = null;
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  readAsDataURL(): void {
    HeldFileReader.reads.push(this);
  }
  // The image editor reads its file this way; that read is not under test.
  readAsBinaryString(): void {
    queueMicrotask(() => this.finish("B"));
  }
  finish(result: string): void {
    this.result = result;
    this.onload?.();
  }
}

const searchContext = {
  search: { batchEditingRecords: null } as unknown as SearchInterface,
  differentSearchForSettingActiveResult: {} as SearchInterface,
};

function renderField(fieldOwner: SampleModel | MixedInventoryBaseRecordCollection, context = searchContext) {
  render(
    <ThemeProvider theme={materialTheme}>
      <SearchContext.Provider value={context}>
        <Image fieldOwner={fieldOwner} alt="preview" />
      </SearchContext.Provider>
    </ThemeProvider>,
  );
}

function chooseFile(buttonLabel: string) {
  fireEvent.change(screen.getByLabelText(buttonLabel), {
    target: { files: [new File(["B"], "b.png", { type: "image/png" })] },
  });
}

describe("Image field with the real file picker", () => {
  beforeEach(() => {
    resetImageMocks();
    stubBlobFetch();
    HeldFileReader.reads = [];
    vi.stubGlobal("FileReader", HeldFileReader);
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  test("a file read that finishes after Cancel and a new edit is dropped", async () => {
    server.record = sampleAttrs({ _links: [{ link: "/A", rel: "image" }] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    await images.resolve("/A");
    await act(() => sample.setEditing(true));
    renderField(sample);

    chooseFile("common:inputs.imageField.replaceImage");
    await act(() => sample.setEditing(false));
    await act(() => sample.setEditing(true));
    mockRootStore.uiStore.setDirty.mockClear();
    act(() => HeldFileReader.reads[0].finish("data:raw"));
    await flush();

    expect(scalings).toHaveLength(0);
    expect(sample.image).toBe(blobUrlOf("/A"));
    expect(sample.newBase64Image).toBeNull();
    expect(mockRootStore.uiStore.setDirty).not.toHaveBeenCalled();
  });

  test("a crop still encoding across Cancel and a new edit is dropped", async () => {
    const user = userEvent.setup();
    const encodings: Array<BlobCallback> = [];
    vi.spyOn(HTMLCanvasElement.prototype, "toBlob").mockImplementation((callback) => {
      encodings.push(callback);
    });
    server.record = sampleAttrs({ _links: [{ link: "/A", rel: "image" }] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    await images.resolve("/A");
    await act(() => sample.setEditing(true));
    renderField(sample);
    await act(flush);

    await user.click(screen.getByRole("button", { name: "common:imageEditingDialog.title" }));
    const editor = await screen.findByRole("dialog");
    await within(editor).findByRole("img");
    await act(flush);
    await user.click(within(editor).getByRole("button", { name: "common:imageEditingDialog.rotateClockwise" }));
    await act(flush);
    await user.click(within(editor).getByRole("button", { name: "common:actions.done" }));
    expect(encodings).toHaveLength(1);

    await act(() => sample.setEditing(false));
    await act(() => sample.setEditing(true));
    mockRootStore.uiStore.setDirty.mockClear();
    act(() => encodings[0](new Blob(["C"], { type: "image/png" })));
    await act(flush);

    expect(HeldFileReader.reads).toHaveLength(0);
    expect(scalings).toHaveLength(0);
    expect(sample.image).toBe(blobUrlOf("/A"));
    expect(sample.newBase64Image).toBeNull();
    expect(mockRootStore.uiStore.setDirty).not.toHaveBeenCalled();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  test("Crop stays disabled while only the thumbnail is shown, and enables when the full image arrives", async () => {
    server.record = sampleAttrs({
      _links: [
        { link: "/A", rel: "image" },
        { link: "/tA", rel: "thumbnail" },
      ],
    });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    await act(() => images.resolve("/tA"));
    await act(() => sample.setEditing(true));
    renderField(sample);

    expect(screen.getByRole("img", { name: "preview" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:imageEditingDialog.title" })).toBeDisabled();

    await act(() => images.resolve("/A"));
    expect(screen.getByRole("button", { name: "common:imageEditingDialog.title" })).toBeEnabled();
  });

  test.each([
    ["arrives", "resolve"],
    ["fails", "reject"],
  ] as const)("in preview mode, a placeholder is shown until the image %s", async (_, outcome) => {
    server.record = sampleAttrs({ _links: [{ link: "/A", rel: "image" }] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    renderField(sample);
    expect(screen.getByRole("progressbar", { name: "inventory:fields.image.loading" })).toBeInTheDocument();
    expect(screen.queryByText("common:values.noValue")).not.toBeInTheDocument();

    const restoreConsole = silenceConsole(["error"], ["Could not load image for SA1"]);
    await act(() => images[outcome]("/A"));
    restoreConsole();

    expect(screen.queryByRole("progressbar")).not.toBeInTheDocument();
    if (outcome === "resolve") {
      expect(screen.getByRole("img", { name: "preview" })).toBeInTheDocument();
    } else {
      expect(screen.getByText("common:values.noValue")).toBeVisible();
    }
  });

  async function samplesWithPendingImages(count: number): Promise<Array<SampleModel>> {
    const records = [];
    for (let id = 1; id <= count; id++) {
      server.record = sampleAttrs({ id, globalId: `SA${id}`, _links: [{ link: `/A${id}`, rel: "image" }] });
      const record = makeMockSample({ id, globalId: `SA${id}` });
      await record.fetchAdditionalInfo();
      records.push(record);
    }
    return records;
  }

  test("a disabled batch field shows how to set the image while images download", async () => {
    renderField(new MixedInventoryBaseRecordCollection(new RsSet(await samplesWithPendingImages(2))));

    expect(screen.getByText("Enable to set image for all items")).toBeVisible();
    expect(screen.queryByText("common:values.noValue")).not.toBeInTheDocument();
  });

  test("a disabled batch field over the limit shows the limit while images download", async () => {
    const records = new RsSet(await samplesWithPendingImages(26));
    renderField(new MixedInventoryBaseRecordCollection(records), {
      ...searchContext,
      search: { batchEditingRecords: records } as unknown as SearchInterface,
    });

    expect(screen.getByText("inventory:fields.image.tooManyToEdit")).toBeVisible();
    expect(screen.queryByText("Enable to set image for all items")).not.toBeInTheDocument();
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
  });

  test("a replacement can be chosen while the saved image is still downloading", async () => {
    server.record = sampleAttrs({ _links: [{ link: "/A", rel: "image" }] });
    const sample = makeMockSample();
    await sample.fetchAdditionalInfo();
    await act(() => sample.setEditing(true));
    renderField(sample);
    expect(screen.getByRole("progressbar", { name: "inventory:fields.image.loading" })).toBeInTheDocument();

    chooseFile("common:inputs.imageField.addImage");
    act(() => HeldFileReader.reads[0].finish("data:raw"));
    await act(async () => {
      scalings[0].resolve("data:B");
      await flush();
    });
    expect(sample.image).toBe("data:B");
    expect(sample.newBase64Image).toBe("data:B");
    expect(screen.queryByRole("progressbar")).not.toBeInTheDocument();

    await act(() => images.resolve("/A"));
    expect(sample.image).toBe("data:B");
    expect(sample.imageLoading).toBe(false);
  });
});
