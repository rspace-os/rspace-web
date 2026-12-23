import { vi } from "vitest";
import type ImageStore from "../../../stores/ImageStore";

/*
 * Test doubles for the image and upload flows of InventoryBaseRecord. Keep
 * this module free of model imports: test files load it from their vi.mock
 * factories for InvApiService and getRootStore.
 */

export type Deferred<T> = {
  promise: Promise<T>;
  resolve: (value: T) => void;
  reject: (error: unknown) => void;
};

export function deferred<T>(): Deferred<T> {
  let resolve: (value: T) => void = () => {};
  let reject: (error: unknown) => void = () => {};
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

export const flush = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

export const blobUrlOf = (link: string): string => `blob:${link}`;

/*
 * Behaves like ImageStore: shares a request in flight, caches a success, and
 * forgets a failure. Each URL resolves or rejects only when the test says so.
 */
function makeFakeImageStore() {
  const inFlight = new Map<string, Deferred<string>>();
  const cache = new Map<string, string>();
  let network: Array<string> = [];
  const fetchImage = vi.fn((url: string): Promise<string> => {
    const cached = cache.get(url);
    if (cached) return Promise.resolve(cached);
    const existing = inFlight.get(url);
    if (existing) return existing.promise;
    const request = deferred<string>();
    inFlight.set(url, request);
    network.push(url);
    return request.promise;
  });
  const take = (url: string): Deferred<string> => {
    const request = inFlight.get(url);
    if (!request) throw new Error(`No request in flight for ${url}`);
    inFlight.delete(url);
    return request;
  };
  // Leases on the fake keep nothing alive: it never evicts.
  const acquireImage = vi.fn((url: string) =>
    fetchImage(url).then((blobUrl) => ({ blobUrl, attach: () => {}, release: () => {} })),
  );
  return {
    fetchImage,
    acquireImage,
    has: (url: string): boolean => cache.has(url),
    isDownloading: (url: string): boolean => inFlight.has(url),
    trim: (): void => {},
    touch: (): void => {},
    attachBlobUrl: (): void => {},
    networkRequests: (url: string): number => network.filter((u) => u === url).length,
    async resolve(url: string): Promise<void> {
      cache.set(url, blobUrlOf(url));
      take(url).resolve(blobUrlOf(url));
      await flush();
    },
    async reject(url: string): Promise<void> {
      take(url).reject(new Error(`Could not fetch ${url}`));
      await flush();
    },
    reset(): void {
      inFlight.clear();
      cache.clear();
      network = [];
      fetchImage.mockClear();
      acquireImage.mockClear();
    },
  };
}

export const images = makeFakeImageStore();

// capImageAt1MB, held until the test releases each scaling
export const scalings: Array<Deferred<string>> = [];
export const capImageAt1MB = vi.fn((): Promise<string> => {
  const scaling = deferred<string>();
  scalings.push(scaling);
  return scaling.promise;
});

export const response = <T>(data: T) => ({
  data,
  status: 200,
  statusText: "OK",
  headers: {},
  config: { headers: {} },
});

const lockOwner = { firstName: "Joe", lastName: "Bloggs", username: "jbloggs" };

/*
 * InvApiService: `query` answers with whatever `serverRecord` holds, edit locks
 * always succeed, and creating a template is refused after recording its body,
 * so tests can assert what would have been posted.
 */
export const server: { record: object | Error } = { record: {} };
export const api = {
  query: vi.fn(() =>
    server.record instanceof Error ? Promise.reject(server.record) : Promise.resolve(response(server.record)),
  ),
  post: vi.fn((url: string) =>
    url.startsWith("editLocks/")
      ? Promise.resolve(response({ status: "LOCKED_OK", remainingTimeInSeconds: 0, lockOwner }))
      : Promise.reject(new Error("refused")),
  ),
  delete: vi.fn(() => Promise.resolve(response({}))),
  update: vi.fn(),
};

export const postedBodies = (url: string): Array<{ newBase64Image?: string | null }> =>
  api.post.mock.calls
    .filter(([u]) => u === url)
    .map((call) => (call as unknown as [string, { newBase64Image?: string | null }])[1]);

type ImageStoreDouble = Pick<
  ImageStore,
  "fetchImage" | "acquireImage" | "has" | "isDownloading" | "trim" | "touch" | "attachBlobUrl"
>;

export const mockRootStore = {
  imageStore: images as ImageStoreDouble,
  uiStore: {
    addAlert: vi.fn(),
    removeAlert: vi.fn(),
    setPageNavigationConfirmation: vi.fn(),
    setDirty: vi.fn(),
    unsetDirty: vi.fn(),
  },
  trackingStore: { trackEvent: vi.fn() },
  unitStore: {
    assertValidUnitId: () => {},
    getUnit: () => ({ label: "ml" }),
  },
  searchStore: {
    search: { replaceResult: vi.fn(), setActiveResult: vi.fn(() => Promise.resolve()) },
    getTemplate: vi.fn(),
  },
  peopleStore: { currentUser: null },
};

/** The base64 data URL fullImageAsBase64 makes from the blob of `link`. */
export const base64Of = (link: string): string => `data:text/plain;base64,${btoa(blobUrlOf(link))}`;

/** Lets `fetch(blobUrl)` return a blob whose text is the blob URL itself. */
export function stubBlobFetch(): void {
  vi.stubGlobal(
    "fetch",
    vi.fn((url: string) => Promise.resolve({ blob: () => Promise.resolve(new Blob([url], { type: "text/plain" })) })),
  );
}

/** Puts a real, bounded ImageStore behind getRootStore until the next reset. */
export function installImageStore(store: ImageStoreDouble): void {
  mockRootStore.imageStore = store;
}

export function resetImageMocks(): void {
  mockRootStore.imageStore = images;
  images.reset();
  scalings.length = 0;
  capImageAt1MB.mockClear();
  server.record = {};
  api.query.mockClear();
  api.post.mockClear();
  api.delete.mockClear();
  api.update.mockReset();
  for (const fn of Object.values(mockRootStore.uiStore)) fn.mockClear();
  mockRootStore.searchStore.search.replaceResult.mockClear();
  mockRootStore.searchStore.search.setActiveResult.mockClear();
}
