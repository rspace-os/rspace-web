import axios from "@/common/axios";
import JwtService from "../../common/JwtService";
import type { BlobUrl, URL as URLType } from "../../util/types";
import type { RootStore } from "./RootStore";

/*
 * A single, centralised image store for fetching and processing images,
 * thereby ensuring the efficient usage of memory and network resources.
 */
export default class ImageStore {
  rootStore: RootStore;
  cache: Map<URLType, BlobUrl>;
  waiting: Map<URLType, Promise<unknown>>;

  constructor(rootStore: RootStore) {
    this.rootStore = rootStore;
    this.cache = new Map();
    this.waiting = new Map();
  }

  async fetchImage(url: URLType): Promise<BlobUrl> {
    const img = this.cache.get(url);
    if (img) return img;

    const waitingPromise = this.waiting.get(url);
    if (waitingPromise) {
      await waitingPromise;
      return this.fetchImage(url);
    }

    const promise = axios<Blob>({
      method: "get",
      url,
      responseType: "blob",
      headers: {
        Authorization: `Bearer ${JwtService.getToken() ?? ""}`,
      },
    });
    this.waiting.set(url, promise as Promise<unknown>);
    let data: Blob;
    try {
      ({ data } = await promise);
    } finally {
      // Clear on failure too, so one failed request does not fail every later caller of this URL.
      this.waiting.delete(url);
    }

    const objectUrl = URL.createObjectURL(data);
    this.cache.set(url, objectUrl);
    return objectUrl;
  }
}
