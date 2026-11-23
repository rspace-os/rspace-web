import { useQuery } from "@tanstack/react-query";
import * as v from "valibot";
import axios from "@/common/axios";
import useOauthToken from "@/hooks/auth/useOauthToken";
import { INVENTORY_PREFIX_ICON_DATA, prefixOf } from "@/Inventory/components/Fields/Link/iconForGlobalId";
import i18n from "@/modules/common/i18n";
import { parseOrThrow } from "@/modules/common/queries/parseOrThrow";
import { getLinkedDocuments as fetchLinkedDocuments } from "@/modules/workspace/linkedRecords";
import type { LinkedRecords, PrivateLinkedRecordsByOwner, ReadableLinkedRecord } from "@/modules/workspace/schema";
import type { LinkableRecord } from "../../stores/definitions/LinkableRecord";
import * as Parsers from "../../util/parsers";
import Result from "../../util/result";
import type { URL as Url } from "../../util/types";
import { type GalleryFile, idToString, type RemoteFile } from "./useGalleryListing";

/**
 * Both desktop and mobile info panels remain mounted in the responsive layout. This keeps a
 * completed request fresh while the second observer and React Strict Mode attach.
 */
const INFO_PANEL_STALE_TIME = 5_000;

/** Converted PDFs stay cached long enough to cover a Gallery session's back and forth. */
const ASPOSE_PDF_GC_TIME = 30 * 60_000;

export type Document = {
  id: number;
  globalId: string;
  name: string;
  permalinkHref: string;
  linkableRecord: LinkableRecord;
};

export type ReferencingInventoryItem = {
  globalId: string;
  name: string;
  type: string;
  relationType: string;
  isAttachment: boolean;
  permalinkHref: string;
  linkableRecord: LinkableRecord;
};

type GetReferencingInventoryItemsParams = {
  globalId: string;
};

type UseReferencingInventoryItemsQueryParams = {
  globalId: string | null;
};

/** The Gallery media-file Global ID prefix; only these targets can be attached by Inventory items. */
const GALLERY_FILE_PREFIX = "GL";

export const galleryQueryKeys = {
  all: ["rspace.gallery"] as const,
  linkedDocuments: (fileId: string) => [...galleryQueryKeys.all, "linkedDocuments", fileId] as const,
  filestoreLinkedDocuments: (filestoreId: string, remotePath: string) =>
    [...galleryQueryKeys.all, "filestoreLinkedDocuments", filestoreId, remotePath] as const,
  referencingInventoryItems: (globalId: string | null) =>
    [...galleryQueryKeys.all, "referencingInventoryItems", globalId] as const,
  asposePdf: (fileId: string, version: number | null) =>
    [...galleryQueryKeys.all, "asposePdf", fileId, version] as const,
};

class LinkableDocument implements LinkableRecord {
  id: number | null;
  globalId: string | null;
  name: string;

  constructor({ id, globalId, name }: { id: number; globalId: string; name: string }) {
    this.id = id;
    this.globalId = globalId;
    this.name = name;
  }

  get recordTypeLabel(): string {
    return i18n.t("common:recordTypes.document.singular");
  }

  get iconName(): string {
    return "document";
  }

  get permalinkURL(): string {
    if (!this.globalId) throw new Error("Impossible");
    return `/globalId/${this.globalId}`;
  }
}

export type LinkedDocuments = {
  documents: ReadonlyArray<Document>;
  /** Per-owner counts of linking documents the caller cannot read (RSDEV-1329). */
  privateByOwner: ReadonlyArray<PrivateLinkedRecordsByOwner>;
};

/**
 * RSDEV-1329: the endpoint returns owner-only placeholder rows (no id/oid/name) for documents the
 * caller cannot read. Those are surfaced as per-owner counts rather than as table rows.
 */
async function getLinkedDocuments(fileId: number): Promise<LinkedDocuments> {
  return toLinkedDocuments(await fetchLinkedDocuments(fileId));
}

function toLinkedDocuments({ readable, privateByOwner }: LinkedRecords): LinkedDocuments {
  return {
    documents: readable.map(({ id, globalId, name }) => ({
      id,
      globalId,
      name,
      permalinkHref: `/globalId/${globalId}`,
      linkableRecord: new LinkableDocument({ id, globalId, name }),
    })),
    privateByOwner,
  };
}

const FilestoreLinkedDocumentsSchema = v.array(
  v.object({
    id: v.optional(v.nullable(v.number())),
    globalId: v.optional(v.nullable(v.string())),
    name: v.optional(v.nullable(v.string())),
    ownerFullName: v.optional(v.nullable(v.string())),
    type: v.optional(v.nullable(v.string())),
    relationType: v.optional(v.nullable(v.string())),
  }),
);

type FilestoreReferencingInventoryItems = {
  items: ReadonlyArray<ReferencingInventoryItem>;
  privateByOwner: ReadonlyArray<PrivateLinkedRecordsByOwner>;
};

type FilestoreLinks = {
  linkedDocuments: LinkedDocuments;
  referencingInventoryItems: FilestoreReferencingInventoryItems;
};

/** Rows with a `type` other than `DOCUMENT` are Inventory items; a row without a `type` is a document. */
async function getFilestoreLinks(filestoreId: string, remotePath: string, token: string): Promise<FilestoreLinks> {
  const { data } = await axios.get<unknown>(
    `/api/v1/gallery/filestores/${filestoreId}/linkedDocuments?remotePath=${encodeURIComponent(remotePath)}`,
    { headers: { Authorization: `Bearer ${token}` } },
  );
  const readable: Array<ReadableLinkedRecord> = [];
  const privateCounts = new Map<string, number>();
  const items: Array<ReferencingInventoryItem> = [];
  const privateItemCounts = new Map<string, number>();
  for (const row of parseOrThrow(FilestoreLinkedDocumentsSchema, data)) {
    const owner = row.ownerFullName ?? "";
    if (row.type != null && row.type !== "DOCUMENT") {
      if (row.globalId) {
        items.push(toReferencingInventoryItem(row.globalId, row.name ?? "", row.type, row.relationType ?? "", false));
      } else {
        privateItemCounts.set(owner, (privateItemCounts.get(owner) ?? 0) + 1);
      }
    } else if (row.id != null && row.globalId) {
      readable.push({
        id: row.id,
        globalId: row.globalId,
        name: row.name ?? "",
        ownerFullName: row.ownerFullName ?? null,
      });
    } else {
      privateCounts.set(owner, (privateCounts.get(owner) ?? 0) + 1);
    }
  }
  return {
    linkedDocuments: toLinkedDocuments({
      readable,
      privateByOwner: Array.from(privateCounts, ([ownerFullName, count]) => ({ ownerFullName, count })),
    }),
    referencingInventoryItems: {
      items,
      privateByOwner: Array.from(privateItemCounts, ([ownerFullName, count]) => ({ ownerFullName, count })),
    },
  };
}

/** Folders and snippets are not media files; the hardened endpoint rejects their ids outright. */
function isLinkableMediaFile(file: GalleryFile): boolean {
  return !(file.isFolder || file.isSnippet || file.isSnippetFolder);
}

export function useLinkedDocumentsQuery(file: GalleryFile) {
  // `id` is null on filesystems that do not support ids. Deriving the key with elseThrow()
  // would throw during render, before `enabled` is consulted, taking the info panel down
  // instead of degrading to an empty state, so the null case disables the query instead.
  const fileId = file.id;
  return useQuery({
    queryKey: galleryQueryKeys.linkedDocuments(idToString(fileId).orElse("")),
    queryFn: () => getLinkedDocuments(fileId as number),
    enabled: fileId !== null && isLinkableMediaFile(file),
    retry: false,
    staleTime: INFO_PANEL_STALE_TIME,
  });
}

function useFilestoreLinksQuery<T>(file: RemoteFile, select: (links: FilestoreLinks) => T) {
  const { getToken } = useOauthToken();
  const filestoreId = idToString(file.path.at(0)?.id ?? null).orElse(null);
  const { remotePath } = file;
  return useQuery({
    queryKey: galleryQueryKeys.filestoreLinkedDocuments(filestoreId ?? "", remotePath),
    queryFn: async () => getFilestoreLinks(filestoreId as string, remotePath, await getToken()),
    select,
    enabled: filestoreId !== null,
    retry: false,
    staleTime: INFO_PANEL_STALE_TIME,
  });
}

const selectLinkedDocuments = (links: FilestoreLinks) => links.linkedDocuments;
const selectReferencingInventoryItems = (links: FilestoreLinks) => links.referencingInventoryItems;

export function useFilestoreLinkedDocumentsQuery(file: RemoteFile) {
  return useFilestoreLinksQuery(file, selectLinkedDocuments);
}

export function useFilestoreReferencingInventoryItemsQuery(file: RemoteFile) {
  return useFilestoreLinksQuery(file, selectReferencingInventoryItems);
}

async function convertToPdfWithAspose(fileId: string, signal: AbortSignal): Promise<Url> {
  const { data } = await axios.get<unknown>(`/Streamfile/ajax/convert/${fileId}?outputFormat=pdf`, { signal });
  const fileName = Parsers.isObject(data)
    .flatMap(Parsers.isNotNull)
    .flatMap(Parsers.getValueWithKey("data"))
    .flatMap(Parsers.isString)
    .orElse(null);
  if (!fileName) throw new Error("Aspose did not return a converted file");
  return `/Streamfile/direct/${fileId}?fileName=${fileName}`;
}

/**
 * The URL of a PDF that Aspose converts the file into, keyed by file id and version. A successful
 * conversion is never refetched while it stays cached, as the server keeps the converted file. A
 * failed one is not retried on window focus or reconnect, as each attempt reruns the conversion on
 * the server. Disabling the query, such as when stepping past the file in the carousel, leaves an
 * in-flight conversion running so that stepping back reuses it; aborting would not stop the
 * server's synchronous conversion anyway. Unmounting the last observer aborts the request, so a
 * file unmounted mid-conversion and revisited may be converted again.
 */
export function useAsposePdfQuery(file: GalleryFile, { enabled }: { enabled: boolean }) {
  const fileId = idToString(file.id).orElse("");
  // Plain useQuery rather than a suspense query: conversion is conditional on `enabled`, and a
  // neighbour's conversion must not suspend the whole carousel.
  return useQuery({
    queryKey: galleryQueryKeys.asposePdf(fileId, file.version ?? null),
    queryFn: ({ signal }) => convertToPdfWithAspose(fileId, signal),
    enabled: enabled && fileId !== "",
    retry: false,
    staleTime: Number.POSITIVE_INFINITY,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    gcTime: ASPOSE_PDF_GC_TIME,
  });
}

/**
 * Fetch Inventory items that link to the target and, for Gallery files, items that attach it.
 * Attachment lookup failures are supplementary and therefore degrade to a links-only result.
 */
export async function getReferencingInventoryItems({
  globalId,
}: GetReferencingInventoryItemsParams): Promise<ReadonlyArray<ReferencingInventoryItem>> {
  const isGalleryFile = globalId.startsWith(GALLERY_FILE_PREFIX);
  const linksBody = axios
    .get<unknown>(`/workspace/getReferencingInventoryItems/${encodeURIComponent(globalId)}`)
    .then((response) => response.data);
  if (!isGalleryFile) return parseReferencingInventoryItems(await linksBody, false);

  const attachmentsBody = axios
    .get<unknown>(`/workspace/getAttachingInventoryItems/${encodeURIComponent(globalId)}`)
    .then((response) => response.data)
    .catch((error: unknown) => {
      console.error(error);
      return { referencingItems: [] };
    });
  const [links, attachments] = await Promise.all([linksBody, attachmentsBody]);
  return [...parseReferencingInventoryItems(links, false), ...parseReferencingInventoryItems(attachments, true)];
}

export function useReferencingInventoryItemsQuery({ globalId }: UseReferencingInventoryItemsQueryParams) {
  return useQuery({
    queryKey: galleryQueryKeys.referencingInventoryItems(globalId),
    queryFn: () => (globalId ? getReferencingInventoryItems({ globalId }) : []),
    enabled: Boolean(globalId),
    retry: false,
    staleTime: INFO_PANEL_STALE_TIME,
  });
}

/** Parse a `{ referencingItems: [...] }` payload into rows, skipping malformed entries. */
function parseReferencingInventoryItems(data: unknown, isAttachment: boolean): Array<ReferencingInventoryItem> {
  const rows: Array<ReferencingInventoryItem> = [];
  Parsers.objectPath(["referencingItems"], data)
    .flatMap(Parsers.isArray)
    .do((items) => {
      for (const item of items) {
        Parsers.isObject(item)
          .flatMap(Parsers.isNotNull)
          .flatMap((obj) => {
            const sourceGlobalId = Parsers.getValueWithKey("sourceGlobalId")(obj).flatMap(Parsers.isString);
            const name = Parsers.getValueWithKey("sourceName")(obj).flatMap(Parsers.isString);
            const type = Parsers.getValueWithKey("sourceType")(obj).flatMap(Parsers.isString);
            const relationType = Parsers.getValueWithKey("relationType")(obj).flatMap(Parsers.isString).orElse("");

            return Result.all(sourceGlobalId, name, type).map(([globalId, itemName, itemType]) =>
              toReferencingInventoryItem(globalId, itemName, itemType, relationType, isAttachment),
            );
          })
          .do((row) => rows.push(row));
      }
    });
  return rows;
}

function toReferencingInventoryItem(
  globalId: string,
  name: string,
  type: string,
  relationType: string,
  isAttachment: boolean,
): ReferencingInventoryItem {
  const iconData = INVENTORY_PREFIX_ICON_DATA[prefixOf(globalId) ?? ""];
  return {
    globalId,
    name,
    type,
    relationType,
    isAttachment,
    permalinkHref: `/globalId/${globalId}`,
    linkableRecord: {
      id: parseInt(globalId.replace(/^[A-Z]{2}/, ""), 10) || null,
      globalId,
      name,
      get recordTypeLabel() {
        return iconData?.recordTypeLabel ?? i18n.t("common:recordTypes.item.singular");
      },
      iconName: iconData?.iconName ?? "container",
      permalinkURL: `/globalId/${globalId}`,
    },
  };
}
