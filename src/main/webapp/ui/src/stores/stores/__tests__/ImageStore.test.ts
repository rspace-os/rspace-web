import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import ImageStore, { type ImageLease } from "../ImageStore";
import type { RootStore } from "../RootStore";
import { fakeHolder, fakeObjectUrls, fakeWeakRefs, imageServer } from "./imageStoreTesting";

const ICON_URL = "/api/inventory/v1/sampleTemplates/0/icon/-1";

describe("ImageStore", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("fetches a shared URL again after a failed request", async () => {
    vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:icon");
    let requests = 0;
    server.use(
      http.get(ICON_URL, () => {
        requests += 1;
        return requests === 1
          ? new HttpResponse(null, { status: 500 })
          : HttpResponse.arrayBuffer(new ArrayBuffer(4), { headers: { "Content-Type": "image/png" } });
      }),
    );
    const store = new ImageStore({} as RootStore);

    await expect(store.fetchImage(ICON_URL)).rejects.toThrow();
    await expect(store.fetchImage(ICON_URL)).resolves.toBe("blob:icon");
    await expect(store.fetchImage(ICON_URL)).resolves.toBe("blob:icon");
    expect(requests).toBe(2);
  });

  describe("bounded full images", () => {
    let urls: ReturnType<typeof fakeObjectUrls>;
    let images: ReturnType<typeof imageServer>;
    let store: ImageStore;

    beforeEach(() => {
      urls = fakeObjectUrls();
      images = imageServer();
      store = new ImageStore({} as RootStore);
      store.maxFullImageBytes = 100;
    });

    /** Loads a full image for a holder, as a record does, and returns its URL. */
    async function load(url: string, holder = fakeHolder(), field: "image" | "locationsImage" = "image") {
      const lease = await store.acquireImage(url);
      lease.attach(holder, field);
      lease.release();
      return lease.blobUrl;
    }

    it("evicts the oldest unleased, unpinned full image past the byte limit and revokes it", async () => {
      images.serve("/images/a", 40);
      images.serve("/images/b", 40);
      images.serve("/images/c", 40);
      const holderA = fakeHolder();
      const a = await load("/images/a", holderA);
      const b = await load("/images/b");
      const c = await load("/images/c");

      expect(urls.decodes(a)).toBe(false);
      expect(holderA.released).toEqual([a]);
      expect(store.has("/images/a")).toBe(false);
      expect(urls.decodes(b)).toBe(true);
      expect(urls.decodes(c)).toBe(true);
    });

    it("counts an entry once when releasing its holder trims again", async () => {
      images.serve("/images/a", 40);
      images.serve("/images/b", 40);
      images.serve("/images/c", 40);
      images.serve("/images/d", 40);
      const holderA = fakeHolder(true);
      const pinned = fakeHolder(true);
      await load("/images/a", holderA);
      const b = await load("/images/b", pinned);
      await load("/images/c", pinned);
      let reentered = false;
      holderA.releaseEvictedImage = () => {
        if (reentered) return;
        reentered = true;
        store.trim();
      };
      holderA.vetoes = false;

      store.trim();
      pinned.vetoes = false;
      await load("/images/d");

      expect(urls.decodes(b)).toBe(false);
    });

    it("a request made while an entry's holders are told of its eviction gets a URL that stays valid", async () => {
      images.serve("/images/a", 40);
      images.serve("/images/b", 40);
      images.serve("/images/c", 40);
      const holderA = fakeHolder();
      await load("/images/a", holderA);
      await load("/images/b");
      let reentrant: Promise<ImageLease> | undefined;
      holderA.releaseEvictedImage = () => {
        reentrant ??= store.acquireImage("/images/a");
      };

      await load("/images/c");
      const lease = await reentrant;

      expect(urls.decodes(lease?.blobUrl)).toBe(true);
      lease?.release();
    });

    it("two distinct completions in one turn, older entries pinned, limit forces eviction", async () => {
      images.serve("/images/a", 40);
      images.serve("/images/b", 40);
      const pinned = fakeHolder(true);
      const a = await load("/images/a", pinned);
      const b = await load("/images/b", pinned);
      const holderC = fakeHolder(true);
      const holderD = fakeHolder(true);

      const pendingC = store.acquireImage("/images/c");
      const pendingD = store.acquireImage("/images/d");
      await images.respond("/images/c", 40);
      await images.respond("/images/d", 40);
      const [leaseC, leaseD] = await Promise.all([pendingC, pendingD]);
      leaseC.attach(holderC, "image");
      leaseD.attach(holderD, "image");
      leaseC.release();
      leaseD.release();

      for (const url of [a, b, leaseC.blobUrl, leaseD.blobUrl]) expect(urls.decodes(url)).toBe(true);
    });

    it.each([
      ["holder first", true],
      ["holder-less first", false],
    ])("shared request, mixed callers, %s", async (_, holderFirst) => {
      const holder = fakeHolder();
      const withHolder = () =>
        store.acquireImage("/images/a").then((lease) => {
          lease.attach(holder, "image");
          lease.release();
          return lease.blobUrl;
        });
      const holderLess = () => store.fetchImage("/images/a");
      const calls = holderFirst ? [withHolder(), holderLess()] : [holderLess(), withHolder()];
      await images.respond("/images/a", 400);
      const results = await Promise.all(calls);

      images.serve("/images/b", 40);
      await load("/images/b");

      expect(images.gets("/images/a")).toBe(1);
      for (const url of results) expect(urls.decodes(url)).toBe(true);
    });

    it("superseded request releases its lease", async () => {
      const pending = store.acquireImage("/images/a");
      await images.respond("/images/a", 400);
      const lease = await pending;
      expect(urls.decodes(lease.blobUrl)).toBe(true);

      lease.release();
      lease.release();

      expect(urls.decodes(lease.blobUrl)).toBe(false);
    });

    it("a joiner of a pending oversized image holds a lease at settlement: one GET, the URL decodes after the first holder releases", async () => {
      const first = store.acquireImage("/images/a");
      const joiner = store.acquireImage("/images/a");
      await images.respond("/images/a", 400);
      const [firstLease, joinerLease] = await Promise.all([first, joiner]);

      firstLease.release();
      expect(urls.decodes(joinerLease.blobUrl)).toBe(true);
      expect(images.gets("/images/a")).toBe(1);

      joinerLease.release();
      expect(urls.decodes(joinerLease.blobUrl)).toBe(false);
    });

    it("an oversized blob without a holder is revoked once released", async () => {
      images.serve("/images/a", 400);
      const a = await load("/images/a");

      expect(urls.decodes(a)).toBe(false);
    });

    it("a vetoed entry stays until a trim after the veto ends", async () => {
      images.serve("/images/a", 400);
      const holder = fakeHolder(true);
      const a = await load("/images/a", holder);
      expect(urls.decodes(a)).toBe(true);

      holder.vetoes = false;
      store.trim();

      expect(urls.decodes(a)).toBe(false);
      expect(holder.released).toEqual([a]);
    });

    it("image and locationsImage share one byte limit", async () => {
      images.serve("/images/a", 60);
      images.serve("/images/l", 60);
      const holder = fakeHolder();
      const a = await load("/images/a", holder, "image");
      const l = await load("/images/l", holder, "locationsImage");

      expect(urls.decodes(a)).toBe(false);
      expect(urls.decodes(l)).toBe(true);
    });

    it("thumbnails and icons stay out of the byte limit and are never evicted", async () => {
      images.serve("/images/t", 400);
      images.serve("/images/a", 60);
      const thumbnail = await store.fetchImage("/images/t");
      const a = await load("/images/a");

      expect(urls.decodes(thumbnail)).toBe(true);
      expect(urls.decodes(a)).toBe(true);
    });

    it("a thumbnail loaded once full images fill the limit evicts none of them", async () => {
      images.serve("/images/a", 60);
      images.serve("/images/b", 40);
      images.serve("/images/t", 400);
      const a = await load("/images/a");
      const b = await load("/images/b");

      const thumbnail = await store.fetchImage("/images/t");

      expect([a, b, thumbnail].map(urls.decodes)).toEqual([true, true, true]);
    });

    it("a holder-less caller joining a full image download makes it permanent before it is inserted", async () => {
      images.serve("/images/a", 60);
      images.serve("/images/b", 40);
      const a = await load("/images/a");
      const b = await load("/images/b");
      const holder = fakeHolder();

      const withHolder = store.acquireImage("/images/m");
      const holderLess = store.fetchImage("/images/m");
      await images.respond("/images/m", 400);
      const lease = await withHolder;
      lease.attach(holder, "image");
      lease.release();
      const m = await holderLess;

      expect([a, b, m].map(urls.decodes)).toEqual([true, true, true]);
      expect(holder.checks).toBe(0);
    });

    it("repeated hits register one holder", async () => {
      images.serve("/images/a", 40);
      images.serve("/images/b", 80);
      const holder = fakeHolder(true);
      await load("/images/a", holder);
      await load("/images/a", holder);
      await load("/images/a", holder);
      const pendingB = store.acquireImage("/images/b");
      const leaseB = await pendingB;
      holder.checks = 0;

      store.trim();

      expect(holder.checks).toBe(1);
      leaseB.release();
    });

    it("a hit refreshes recency", async () => {
      images.serve("/images/a", 40);
      images.serve("/images/b", 40);
      images.serve("/images/c", 40);
      const a = await load("/images/a");
      const b = await load("/images/b");
      await load("/images/a");
      await load("/images/c");

      expect(urls.decodes(a)).toBe(true);
      expect(urls.decodes(b)).toBe(false);
    });

    it("dead holders are pruned", async () => {
      const weakRefs = fakeWeakRefs();
      store = new ImageStore({} as RootStore);
      store.maxFullImageBytes = 100;
      images.serve("/images/a", 400);
      const holder = fakeHolder(true);
      const a = await load("/images/a", holder);
      expect(urls.decodes(a)).toBe(true);

      weakRefs.collect(holder);
      store.trim();

      expect(urls.decodes(a)).toBe(false);
      expect(holder.released).toEqual([]);
    });

    it("a failed request inserts nothing and a later request fetches again", async () => {
      const failed = store.acquireImage("/images/a");
      await images.fail("/images/a");
      await expect(failed).rejects.toThrow();
      expect(store.has("/images/a")).toBe(false);

      const retry = store.acquireImage("/images/a");
      await images.respond("/images/a", 40);
      const lease = await retry;

      expect(urls.decodes(lease.blobUrl)).toBe(true);
      expect(images.gets("/images/a")).toBe(2);
    });

    it("attachBlobUrl registers a holder on the entry with that URL", async () => {
      images.serve("/images/a", 400);
      const lease = await store.acquireImage("/images/a");
      const copy = fakeHolder(true);
      store.attachBlobUrl(lease.blobUrl, copy, "image");
      store.attachBlobUrl("data:image/png;base64,AA", copy, "image");
      lease.release();

      expect(urls.decodes(lease.blobUrl)).toBe(true);
    });
  });
});
