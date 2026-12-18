import { useEffect, useState } from "react";
import type InventoryBaseRecord from "../stores/models/InventoryBaseRecord";
import type { FullImageField } from "../stores/stores/ImageStore";

type Source = InventoryBaseRecord | Iterable<InventoryBaseRecord> | null | undefined;

const recordsOf = (source: Source): Array<InventoryBaseRecord> => {
  if (!source) return [];
  if (Symbol.iterator in source) return [...source];
  return [source];
};

/**
 * Pins the full image `field` of every record in `source` while the calling
 * component is mounted, so ImageStore does not evict what it shows. With
 * `fetch`, an image evicted earlier is fetched again; a failure is logged and
 * reported as `failed`, and a remount or a change of record or link retries.
 * Pass a stable source: a record, or a collection's own set of records.
 */
export function useRetainedImages(
  source: Source,
  field: FullImageField,
  { fetch = true }: { fetch?: boolean } = {},
): { failed: boolean } {
  const [failed, setFailed] = useState(false);
  const links = recordsOf(source)
    .map((record) => record._links[field] ?? "")
    .join("\n");

  // links is in the dependencies so that a changed link retries.
  useEffect(() => {
    const records = recordsOf(source);
    const releases = records.map((record) => record.retainImage(field));
    let mounted = true;
    setFailed(false);
    if (fetch) {
      for (const record of records) {
        record.ensureImage(field).catch((error: unknown) => {
          console.warn(`Could not load ${field} for ${record.globalId ?? "UNKNOWN"}`, error);
          if (mounted) setFailed(true);
        });
      }
    }
    return () => {
      mounted = false;
      for (const release of releases) release();
    };
  }, [source, field, fetch, links]);

  return { failed };
}

/** useRetainedImages for a single record. */
export function useRetainedImage(
  record: InventoryBaseRecord | null | undefined,
  field: FullImageField,
  options?: { fetch?: boolean },
): { failed: boolean } {
  return useRetainedImages(record, field, options);
}
