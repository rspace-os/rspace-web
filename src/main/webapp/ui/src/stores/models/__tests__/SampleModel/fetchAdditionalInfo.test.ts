import { describe, expect, test, vi } from "vitest";
import InvApiService from "../../../../common/InvApiService";
import { makeMockTemplate } from "../TemplateModel/mocking";
import { makeMockSample, sampleAttrs } from "./mocking";

const mockRootStore = {
  unitStore: {
    assertValidUnitId: () => {},
    getUnit: () => ({ label: "ml" }),
  },
  uiStore: {
    addAlert: () => {},
    setPageNavigationConfirmation: () => {},
    setDirty: () => {},
  },
  searchStore: {
    getTemplate: vi.fn().mockRejectedValue(new Error("Test error")),
  },
  imageStore: {
    fetchImage: vi.fn<(url: string) => Promise<string>>(),
    // Full images take a lease; here it is the fetchImage double with nothing to release.
    acquireImage(url: string) {
      return this.fetchImage(url).then((blobUrl) => ({ blobUrl, attach: () => {}, release: () => {} }));
    },
  },
};

const respondWith = (data: object) =>
  Promise.resolve({
    data,
    status: 200,
    statusText: "OK",
    headers: {},
    // biome-ignore lint/suspicious/noExplicitAny: axios config is not under test
    config: {} as any,
  });

vi.mock("../../../../common/InvApiService", () => ({
  default: {
    query: () => ({}),
  },
}));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => mockRootStore,
}));
describe("fetchAdditionalInfo", () => {
  test("Subsequent invocations await the completion of prior in-progress invocations.", async () => {
    const template = makeMockTemplate();
    mockRootStore.searchStore.getTemplate.mockImplementation(() => Promise.resolve(template));
    const sample = makeMockSample({
      templateId: 1,
    });
    vi.spyOn(InvApiService, "query").mockImplementation(() =>
      Promise.resolve({
        data: {
          ...sampleAttrs(),
          templateId: 1,
        },
        status: 200,
        statusText: "OK",
        headers: {},
        // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
        config: {} as any,
      }),
    );
    let firstCallDone = false;
    void sample.fetchAdditionalInfo().then(() => {
      firstCallDone = true;
    });
    await sample.fetchAdditionalInfo();
    /*
     * The second call should not have resolved until the first resolved and
     * set firstCallDone to true
     */
    expect(firstCallDone).toBe(true);
    /*
     * The fetching of the sample's template should also complete before
     * fetchAdditionalInfo resolves
     */
    expect(sample.template).toEqual(template);
  });
  test("A solitary call fully awaits the template fetch before resolving (RSDEV-1309 regression).", async () => {
    const template = makeMockTemplate();
    mockRootStore.searchStore.getTemplate.mockImplementation(() => Promise.resolve(template));
    const sample = makeMockSample({
      templateId: 1,
    });
    vi.spyOn(InvApiService, "query").mockImplementation(() =>
      Promise.resolve({
        data: {
          ...sampleAttrs(),
          templateId: 1,
        },
        status: 200,
        statusText: "OK",
        headers: {},
        // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
        config: {} as any,
      }),
    );

    await sample.fetchAdditionalInfo();

    // The bug this guards against (see fetchAdditionalInfo's own doc comment): awaiting a
    // *solitary* call used to resolve before the template fetch - and even the base class's own
    // fetchAdditionalInfo - had actually finished, so `sample.template` would still be null here.
    // The "Subsequent invocations" test above only exercises the concurrent-second-call path,
    // which was already correct before the fix; this is the path that was actually broken.
    expect(sample.template).toEqual(template);
  });
  test("Discards a stale refresh, with a warning, if editing starts while the fetch is in flight (RSDEV-1309).", async () => {
    const consoleWarnSpy = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    const sample = makeMockSample({ name: "My in-progress edit" });
    let resolveQuery:
      | ((value: {
          data: unknown;
          status: number;
          statusText: string;
          headers: object;
          // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
          config: any;
        }) => void)
      | undefined;
    vi.spyOn(InvApiService, "query").mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveQuery = resolve;
        }),
    );

    const fetchPromise = sample.fetchAdditionalInfo();
    // The record starts being edited while the fetch is still in flight - the exact race the
    // guard at InventoryBaseRecord.tsx's fetchAdditionalInfo (the "if (this.editing)" check) exists
    // for.
    sample.editing = true;
    resolveQuery?.({
      data: { ...sampleAttrs(), name: "Stale server name" },
      status: 200,
      statusText: "OK",
      headers: {},
      // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
      config: {} as any,
    });
    await fetchPromise;

    // The in-flight edit must not be silently discarded by a snapshot fetched before editing
    // began.
    expect(sample.name).toBe("My in-progress edit");
    expect(consoleWarnSpy).toHaveBeenCalledWith(expect.stringContaining("Discarding a stale additional-info refresh"));
    consoleWarnSpy.mockRestore();
  });

  test("Calls made on a sample without a template should resolve.", async () => {
    const sample = makeMockSample();
    vi.spyOn(InvApiService, "query").mockImplementation(() =>
      Promise.resolve({
        data: sampleAttrs(),
        status: 200,
        statusText: "OK",
        headers: {},
        // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
        config: {} as any,
      }),
    );
    await expect(sample.fetchAdditionalInfo()).resolves.toBeUndefined();
  });

  test("resolves without waiting for the image", async () => {
    mockRootStore.imageStore.fetchImage.mockImplementation(() => new Promise(() => {}));
    const sample = makeMockSample();
    vi.spyOn(InvApiService, "query").mockImplementation(() =>
      respondWith(sampleAttrs({ _links: [{ link: "/images/1", rel: "image" }] })),
    );

    const outcome = await Promise.race([
      sample.fetchAdditionalInfo().then(() => "resolved"),
      new Promise((resolve) => setTimeout(() => resolve("timed out"), 1000)),
    ]);

    expect(outcome).toBe("resolved");
    expect(sample.loading).toBe(false);
    expect(sample.infoLoaded).toBe(true);
    expect(sample.imageLoading).toBe(true);
  });

  test("a thumbnail 404 during a refresh is handled once", async () => {
    const addAlert = vi.spyOn(mockRootStore.uiStore, "addAlert");
    // Vitest fails the run on an unhandled rejection, so none may escape here.
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    try {
      mockRootStore.imageStore.fetchImage.mockImplementation((url) =>
        url === "/thumbnails/1" ? Promise.reject(new Error("404")) : Promise.resolve(`blob:${url}`),
      );
      const sample = makeMockSample();
      vi.spyOn(InvApiService, "query").mockImplementation(() =>
        respondWith(sampleAttrs({ _links: [{ link: "/thumbnails/1", rel: "thumbnail" }] })),
      );

      await sample.fetchAdditionalInfo();
      await new Promise((resolve) => setTimeout(resolve, 0));

      expect(addAlert).not.toHaveBeenCalled();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(mockRootStore.imageStore.fetchImage.mock.calls.filter(([url]) => url === "/thumbnails/1")).toHaveLength(1);
    } finally {
      vi.restoreAllMocks();
      mockRootStore.imageStore.fetchImage.mockReset();
    }
  });
});
