import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import type { AxiosResponse } from "@/common/axios";
import ElnApiService from "../../../../common/ElnApiService";
import ApiService from "../../../../common/InvApiService";
import type { GalleryFile } from "../../../../eln/gallery/useGalleryListing";
import { ExistingAttachment, newAttachment, newGalleryAttachment } from "../../AttachmentModel";

vi.mock("../../../stores/getRootStore", () => ({
  default: () => ({ trackingStore: { trackEvent: () => {} } }),
})); // break import cycle

const blobResponse = (data: Blob): AxiosResponse<Blob> =>
  ({
    data,
    status: 200,
    statusText: "OK",
    headers: {},
    config: {},
  }) as AxiosResponse<Blob>;

const existingAttachment = (name: string = "foo.txt") =>
  new ExistingAttachment(
    {
      id: 1,
      name,
      size: 3,
      globalId: "IF1",
      contentMimeType: name.endsWith(".png") ? "image/png" : "text/plain",
      _links: [{ rel: "enclosure", link: "MOCK_URL" }],
    },
    "",
    () => {},
  );

const originalUrlMethods = {
  createObjectURL: Object.getOwnPropertyDescriptor(URL, "createObjectURL"),
  revokeObjectURL: Object.getOwnPropertyDescriptor(URL, "revokeObjectURL"),
};

const restoreUrlMethods = () => {
  for (const [name, descriptor] of Object.entries(originalUrlMethods)) {
    if (descriptor) Object.defineProperty(URL, name, descriptor);
    else Reflect.deleteProperty(URL, name);
  }
};

let createObjectURL: ReturnType<typeof vi.fn<(blob: Blob) => string>>;
let revokeObjectURL: ReturnType<typeof vi.fn<(url: string) => void>>;

beforeEach(() => {
  vi.useFakeTimers();
  let next = 1;
  createObjectURL = vi.fn<(blob: Blob) => string>(() => `blob:${next++}`);
  revokeObjectURL = vi.fn<(url: string) => void>();
  Object.defineProperty(URL, "createObjectURL", { configurable: true, writable: true, value: createObjectURL });
  Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: revokeObjectURL });
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  restoreUrlMethods();
});

describe("download", () => {
  test("revokes the URL it created for an existing attachment's download, after the delay", async () => {
    vi.spyOn(ApiService, "query").mockResolvedValue(blobResponse(new Blob(["abc"])));
    const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});

    await existingAttachment().download();

    expect(click).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(39_000);
    expect(revokeObjectURL).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1_000);
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:1");
    expect(revokeObjectURL).not.toHaveBeenCalledWith("foo.txt");
  });

  test("does not keep a downloaded file on the attachment", async () => {
    vi.spyOn(ApiService, "query").mockResolvedValue(blobResponse(new Blob(["abc"])));
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    const attachment = existingAttachment();

    await attachment.download();

    expect(attachment.file).toBeFalsy();
  });

  test("revokes the URL it created for a newly uploaded attachment's download", async () => {
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    const attachment = newAttachment(new File(["abc"], "bar.txt"), null, () => {});

    await attachment.download();

    vi.advanceTimersByTime(40_000);
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:1");
  });

  test("downloads a Gallery file chosen in the picker before the record is saved", async () => {
    const query = vi.spyOn(ElnApiService, "query").mockResolvedValue(blobResponse(new Blob(["abc"])));
    const clicked: Array<{ href: string; download: string }> = [];
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
      clicked.push({ href: this.href, download: this.download });
    });
    const file = { id: 7, globalId: "GL7", name: "image.png", size: 3 } as unknown as GalleryFile;
    const attachment = newGalleryAttachment(file, () => {});

    await attachment.download();
    vi.advanceTimersByTime(40_000);
    await attachment.download();
    vi.advanceTimersByTime(40_000);

    expect(query).toHaveBeenCalledWith("files/7/file", expect.any(URLSearchParams), true);
    expect(clicked).toEqual([
      { href: "blob:1", download: "image.png" },
      { href: "blob:2", download: "image.png" },
    ]);
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:1");
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:2");
  });
});

describe("setImageLink", () => {
  test("revokes the previous preview link when a new one is made", async () => {
    vi.spyOn(ApiService, "query").mockResolvedValue(blobResponse(new Blob(["abc"])));
    const attachment = existingAttachment("foo.png");

    await attachment.setImageLink();
    await attachment.setImageLink();

    expect(revokeObjectURL).toHaveBeenCalledWith("blob:1");
    expect(attachment.imageLink).toBe("blob:2");
  });
});
