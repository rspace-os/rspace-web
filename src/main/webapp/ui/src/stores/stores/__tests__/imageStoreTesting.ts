import { HttpResponse, http } from "msw/http";
import { vi } from "vitest";
import { server } from "@/__tests__/mswServer";

/*
 * Object URLs that stop decoding once revoked: createObjectURL keeps the blob
 * and returns blob:fake/<n>, revokeObjectURL forgets it.
 */
export function fakeObjectUrls() {
  const live = new Map<string, Blob>();
  let next = 0;
  vi.spyOn(URL, "createObjectURL").mockImplementation((blob: Blob | MediaSource) => {
    next += 1;
    const url = `blob:fake/${next}`;
    live.set(url, blob as Blob);
    return url;
  });
  vi.spyOn(URL, "revokeObjectURL").mockImplementation((url: string) => {
    live.delete(url);
  });
  return {
    decodes: (url: string | null | undefined): boolean => Boolean(url && live.has(url)),
    /** The size of the blob behind a live URL, which tests use to tell images apart. */
    sizeOf: (url: string): number | undefined => live.get(url)?.size,
    liveCount: (): number => live.size,
  };
}

type Held = { resolve: (bytes: number) => void; reject: () => void };

/*
 * Answers GET /images/<name>. A name passed to `serve` answers at once with a
 * body of that many bytes, one passed to `refuse` with a 500; any other name
 * waits until the test calls `respond` or `fail`.
 */
export function imageServer() {
  const sizes = new Map<string, number | "refused">();
  const held = new Map<string, Array<Held>>();
  const gets = new Map<string, number>();
  server.use(
    http.get("/images/:name", ({ params }) => {
      const url = `/images/${String(params.name)}`;
      gets.set(url, (gets.get(url) ?? 0) + 1);
      const size = sizes.get(url);
      const body = (bytes: number) =>
        HttpResponse.arrayBuffer(new ArrayBuffer(bytes), { headers: { "Content-Type": "image/png" } });
      if (size === "refused") return new HttpResponse(null, { status: 500 });
      if (size !== undefined) return body(size);
      return new Promise<Response>((resolve) => {
        const queue = held.get(url) ?? [];
        queue.push({
          resolve: (bytes) => resolve(body(bytes)),
          reject: () => resolve(new HttpResponse(null, { status: 500 })),
        });
        held.set(url, queue);
      });
    }),
  );
  const take = async (url: string): Promise<Held> => {
    await vi.waitFor(() => {
      if (!held.get(url)?.length) throw new Error(`No request held for ${url}`);
    });
    const request = held.get(url)?.shift();
    if (!request) throw new Error(`No request held for ${url}`);
    return request;
  };
  return {
    serve(url: string, bytes: number): void {
      sizes.set(url, bytes);
    },
    refuse(url: string): void {
      sizes.set(url, "refused");
    },
    async respond(url: string, bytes: number): Promise<void> {
      (await take(url)).resolve(bytes);
    },
    async fail(url: string): Promise<void> {
      (await take(url)).reject();
    },
    gets: (url: string): number => gets.get(url) ?? 0,
  };
}

/** A holder whose veto the test controls. */
export function fakeHolder(vetoes = false) {
  const holder = {
    vetoes,
    checks: 0,
    released: [] as Array<string>,
    canEvictImage: () => {
      holder.checks += 1;
      return !holder.vetoes;
    },
    releaseEvictedImage: (_field: string, blobUrl: string) => {
      holder.released.push(blobUrl);
    },
  };
  return holder;
}

/** A WeakRef whose targets the test can mark as collected. */
export function fakeWeakRefs() {
  const collected = new WeakSet<object>();
  class FakeWeakRef<T extends object> {
    private readonly target: T;
    constructor(target: T) {
      this.target = target;
    }
    deref(): T | undefined {
      return collected.has(this.target) ? undefined : this.target;
    }
  }
  vi.stubGlobal("WeakRef", FakeWeakRef);
  return { collect: (target: object) => collected.add(target) };
}
