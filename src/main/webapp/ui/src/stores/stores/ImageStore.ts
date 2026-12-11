import axios from "@/common/axios";
import JwtService from "../../common/JwtService";
import type { BlobUrl, URL as URLType } from "../../util/types";
import type { RootStore } from "./RootStore";

/** The combined size of the full images (`image` and `locationsImage`) kept for records not in use. */
export const MAX_FULL_IMAGE_BYTES = 50 * 1024 * 1024;

export type FullImageField = "image" | "locationsImage";

/** A record that shows a full image and can veto, or be told about, its eviction. */
export interface EvictableImageHolder {
  /** False while the holder still needs `blobUrl` in `field`. */
  canEvictImage(field: FullImageField, blobUrl: BlobUrl): boolean;
  /** Called when `blobUrl` is about to be revoked. */
  releaseEvictedImage(field: FullImageField, blobUrl: BlobUrl): void;
}

/**
 * Keeps an image's blob URL alive until released. Release once the URL is
 * assigned, after `attach` registers whoever shows it, or once it is not needed.
 */
export type ImageLease = {
  blobUrl: BlobUrl;
  attach(holder: EvictableImageHolder, field: FullImageField): void;
  release(): void;
};

type Entry = {
  blobUrl: BlobUrl;
  bytes: number;
  /** Thumbnails and icons, fetched without a holder, are never evicted and do not count. */
  permanent: boolean;
  leases: number;
  holders: Array<{ ref: WeakRef<EvictableImageHolder>; field: FullImageField }>;
};

/*
 * A single, centralised image store for fetching and processing images,
 * thereby ensuring the efficient usage of memory and network resources.
 *
 * Full images are evicted, oldest first, once they exceed maxFullImageBytes,
 * but never while leased or while a live holder vetoes it.
 */
export default class ImageStore {
  rootStore: RootStore;
  maxFullImageBytes: number = MAX_FULL_IMAGE_BYTES;
  /** In least recently used order. */
  private entries: Map<URLType, Entry> = new Map();
  private waiting: Map<URLType, Promise<Entry>> = new Map();
  /** Leases promised to the callers of a request in flight. */
  private pendingLeases: Map<URLType, number> = new Map();
  /** Requests in flight with a holder-less caller, whose entry is inserted as permanent. */
  private pendingPermanent: Set<URLType> = new Set();
  /** The bytes of the entries that are not permanent, which trim keeps under the limit. */
  private evictableBytes = 0;

  constructor(rootStore: RootStore) {
    this.rootStore = rootStore;
  }

  /** For holder-less callers such as thumbnails and template icons; the URL stays valid. */
  async fetchImage(url: URLType): Promise<BlobUrl> {
    // Marked before the entry is inserted, so a thumbnail never counts towards the limit or evicts a full image.
    const entry = this.entries.get(url);
    if (entry) this.makePermanent(entry);
    else this.pendingPermanent.add(url);
    const lease = await this.acquireImage(url);
    const inserted = this.entries.get(url);
    if (inserted) this.makePermanent(inserted);
    lease.release();
    return lease.blobUrl;
  }

  has(url: URLType): boolean {
    return this.entries.has(url);
  }

  isDownloading(url: URLType): boolean {
    return this.waiting.has(url);
  }

  /*
   * The lease is counted before this returns, so an entry inserted by a
   * request this call joins cannot be evicted before the caller resumes.
   */
  acquireImage(url: URLType): Promise<ImageLease> {
    const entry = this.entries.get(url);
    if (entry) {
      entry.leases += 1;
      this.entries.delete(url);
      this.entries.set(url, entry);
      this.pruneHolders(entry);
      return Promise.resolve(this.leaseOf(entry));
    }
    this.pendingLeases.set(url, (this.pendingLeases.get(url) ?? 0) + 1);
    let request = this.waiting.get(url);
    if (!request) {
      request = this.download(url);
      this.waiting.set(url, request);
    }
    return request.then((inserted) => this.leaseOf(inserted));
  }

  /** Registers a holder on the entry for `blobUrl`; does nothing for other URLs, such as data URLs. */
  attachBlobUrl(blobUrl: string, holder: EvictableImageHolder, field: FullImageField): void {
    const found = this.findByBlobUrl(blobUrl);
    if (found) this.attach(found[1], holder, field);
  }

  /** Marks the entry for `blobUrl` as the most recently used; does nothing for other URLs. */
  touch(blobUrl: string): void {
    const found = this.findByBlobUrl(blobUrl);
    if (!found) return;
    const [url, entry] = found;
    this.entries.delete(url);
    this.entries.set(url, entry);
  }

  /** Evicts the oldest evictable full images until they fit, or none is evictable. */
  trim(): void {
    if (this.evictableBytes <= this.maxFullImageBytes) return;
    for (const [url, entry] of [...this.entries]) {
      if (this.evictableBytes <= this.maxFullImageBytes) return;
      // A reaction to a released holder may have trimmed again and evicted this entry already.
      if (this.entries.get(url) !== entry) continue;
      if (entry.permanent || entry.leases > 0) continue;
      const holders = this.pruneHolders(entry);
      if (holders.some(({ holder, field }) => !holder.canEvictImage(field, entry.blobUrl))) continue;
      // Removed before holders are told, so a request they make in reaction downloads afresh.
      this.entries.delete(url);
      this.evictableBytes -= entry.bytes;
      for (const { holder, field } of holders) holder.releaseEvictedImage(field, entry.blobUrl);
      URL.revokeObjectURL(entry.blobUrl);
    }
  }

  private async download(url: URLType): Promise<Entry> {
    try {
      const { data } = await axios<Blob>({
        method: "get",
        url,
        responseType: "blob",
        headers: {
          Authorization: `Bearer ${JwtService.getToken() ?? ""}`,
        },
      });
      const entry: Entry = {
        blobUrl: URL.createObjectURL(data),
        bytes: data.size,
        permanent: this.pendingPermanent.has(url),
        leases: this.pendingLeases.get(url) ?? 0,
        holders: [],
      };
      this.entries.set(url, entry);
      if (!entry.permanent) this.evictableBytes += entry.bytes;
      this.pendingLeases.delete(url);
      this.trim();
      return entry;
    } finally {
      // Clear on failure too, so one failed request does not fail every later caller of this URL.
      this.waiting.delete(url);
      this.pendingLeases.delete(url);
      this.pendingPermanent.delete(url);
    }
  }

  private findByBlobUrl(blobUrl: string): [URLType, Entry] | undefined {
    for (const [url, entry] of this.entries) {
      if (entry.blobUrl === blobUrl) return [url, entry];
    }
    return undefined;
  }

  private makePermanent(entry: Entry): void {
    if (entry.permanent) return;
    entry.permanent = true;
    this.evictableBytes -= entry.bytes;
  }

  private leaseOf(entry: Entry): ImageLease {
    let released = false;
    return {
      blobUrl: entry.blobUrl,
      attach: (holder, field) => this.attach(entry, holder, field),
      release: () => {
        if (released) return;
        released = true;
        entry.leases -= 1;
        this.trim();
      },
    };
  }

  private attach(entry: Entry, holder: EvictableImageHolder, field: FullImageField): void {
    const live = this.pruneHolders(entry);
    if (live.some((h) => h.holder === holder && h.field === field)) return;
    entry.holders.push({ ref: new WeakRef(holder), field });
  }

  /** Drops holders that have been garbage collected and returns the live ones. */
  private pruneHolders(entry: Entry): Array<{ holder: EvictableImageHolder; field: FullImageField }> {
    const live: Array<{ holder: EvictableImageHolder; field: FullImageField }> = [];
    entry.holders = entry.holders.filter(({ ref, field }) => {
      const holder = ref.deref();
      if (holder) live.push({ holder, field });
      return Boolean(holder);
    });
    return live;
  }
}
