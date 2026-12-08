import { ThemeProvider } from "@mui/material/styles";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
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
import type SampleModel from "../../../../stores/models/SampleModel";
import materialTheme from "../../../../theme";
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
  finish(result: string): void {
    this.result = result;
    this.onload?.();
  }
}

const searchContext = {
  search: { batchEditingRecords: null } as unknown as SearchInterface,
  differentSearchForSettingActiveResult: {} as SearchInterface,
};

function renderField(sample: SampleModel) {
  render(
    <ThemeProvider theme={materialTheme}>
      <SearchContext.Provider value={searchContext}>
        <Image fieldOwner={sample} alt="preview" />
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
