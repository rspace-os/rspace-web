import { type AnyRouter, useRouter } from "@tanstack/react-router";
import { parseAsString, useQueryStates } from "nuqs";
import { useState } from "react";
import { parameterNames, type TableViewDescriptor, tableViewStorageKey } from "../persistence";
import {
  emptyRawTableView,
  type RawTableView,
  readRawTableView,
  readStoredTableView,
  removeStoredTableView,
} from "../utils/viewStorage";

/** Where a table's raw view lives: component state, or the URL (and, through the route, storage). */
export type TableViewStore = {
  raw: RawTableView;
  /** Changes with the raw view and with the store's identity. */
  rawSignature: string;
  signatureOf: (raw: RawTableView) => string;
  write: (next: RawTableView) => void;
  remove: () => void;
  /** Stored view that cannot be restored, kept for RestoredViewIssue. */
  malformed: boolean;
};

const rawViewParsers = {
  search: parseAsString,
  where: parseAsString,
  columns: parseAsString,
  sort: parseAsString,
};

const localSignature = (raw: RawTableView) => JSON.stringify(["local", raw]);

export function useLocalTableView(): TableViewStore {
  const [raw, setRaw] = useState(emptyRawTableView);
  return {
    raw,
    rawSignature: localSignature(raw),
    signatureOf: localSignature,
    write: setRaw,
    remove: () => setRaw(emptyRawTableView),
    malformed: false,
  };
}

/**
 * Whether the router's current location is still the page it has rendered. The router keeps the old page mounted
 * while the next one loads, and nuqs writes into the current location, so a write then would land on the next page.
 * Without a router (nuqs testing adapter) there is no other page.
 */
function useOnRenderedPage(): () => boolean {
  const router: AnyRouter | undefined = useRouter({ warn: false });
  return () => {
    const rendered = router?.state.resolvedLocation;
    return rendered === undefined || rendered.pathname === router?.latestLocation.pathname;
  };
}

/** Reads and writes the table's URL parameters. Restoring and saving the stored view is the route's job. */
export function useUrlTableView(descriptor: TableViewDescriptor): TableViewStore {
  const names = parameterNames(descriptor);
  const storageKey = tableViewStorageKey(descriptor);
  // All readers of these nuqs keys use strings. Its shared state broadcasts parsed values,
  // so mixing a raw reader and typed parsers would pass arrays/ASTs into the raw reader.
  const [url, setUrl] = useQueryStates(rawViewParsers, { history: "replace", urlKeys: names });
  const onRenderedPage = useOnRenderedPage();
  const identity = JSON.stringify([names, storageKey]);
  const hasUrl = Object.values(url).some((value) => value !== null);
  const readMalformed = () =>
    descriptor.malformed === "issue" &&
    !hasUrl &&
    readRawTableView(readStoredTableView(storageKey), descriptor.defaultColumns) === "malformed";
  const [malformed, setMalformed] = useState(() => ({ identity, value: readMalformed() }));
  let current = malformed;
  if (current.identity !== identity) current = { identity, value: readMalformed() };
  // A URL view replaces the stored one, so a later return to the defaults is not reported as malformed.
  if (current.value && hasUrl) current = { identity, value: false };
  if (current !== malformed) setMalformed(current);
  const signatureOf = (raw: RawTableView) => JSON.stringify([identity, raw]);
  return {
    raw: url,
    rawSignature: signatureOf(url),
    signatureOf,
    write: (next) => {
      if (onRenderedPage()) void setUrl(next);
    },
    remove: () => {
      if (!onRenderedPage()) return;
      setMalformed({ identity, value: false });
      removeStoredTableView(storageKey);
      void setUrl(emptyRawTableView);
    },
    malformed: current.value,
  };
}
