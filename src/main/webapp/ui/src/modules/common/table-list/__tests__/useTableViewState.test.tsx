import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, renderHook, screen, waitFor } from "@testing-library/react";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import {
  Activity,
  type ReactNode,
  StrictMode,
  Suspense,
  startTransition,
  use,
  useEffect,
  useLayoutEffect,
  useState,
  useSyncExternalStore,
} from "react";
import { flushSync } from "react-dom";
import { describe, expect, it, vi } from "vitest";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { initialQueryState, usePersistedTableList, useTableList } from "../hooks/useTableList";
import { useTableViewState } from "../hooks/useTableViewState";
import type { TableViewStore } from "../hooks/useTableViewStore";
import { tableViewDescriptor } from "../persistence";
import type { CollectionQueryState, FilterExpression } from "../types";
import { emptyRawTableView, parseRawTableView, type RawTableView } from "../utils/viewStorage";

type TestRecord = { id: string; title: string; owner: string; score: number };
type State = CollectionQueryState<TestRecord>;
type Commit = (update: (state: State) => State) => void;

const config = resolveCollectionConfig<TestRecord>({
  slug: "records",
  idField: "id",
  useAsTitle: "title",
  labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
  defaultColumns: ["title", "owner"],
  fields: [
    { name: "id", type: "text", labelKey: "tableListExamples:fields.id", list: false },
    { name: "title", type: "text", labelKey: "tableListExamples:fields.title" },
    { name: "owner", type: "text", labelKey: "tableListExamples:fields.owner" },
    { name: "score", type: "number", labelKey: "tableListExamples:fields.score" },
  ],
});
const base = initialQueryState(config);

/** A raw view whose search is this value cannot be adopted, like a view waiting for metadata. */
const blockedSearch = "blocked";
const resolve = (raw: RawTableView) => (raw.search === blockedSearch ? null : parseRawTableView(raw, config));
const rawView = (members: Partial<RawTableView> = {}): RawTableView => ({ ...emptyRawTableView, ...members });

/** A store over `raw` that records every write and hands it to `apply`. */
function spyStore(
  raw: RawTableView,
  writes: RawTableView[],
  apply: (next: RawTableView) => void = () => undefined,
  identity = "local",
): TableViewStore {
  const signatureOf = (next: RawTableView) => JSON.stringify([identity, next]);
  return {
    raw,
    rawSignature: signatureOf(raw),
    signatureOf,
    write: (next) => {
      writes.push(next);
      apply(next);
    },
    remove: () => apply(emptyRawTableView),
    malformed: false,
  };
}

const search =
  (value: string) =>
  (state: State): State => ({ ...state, filters: { ...state.filters, search: value } });
const sortBy =
  (field: "title" | "owner" | "score" | null) =>
  (state: State): State => ({ ...state, sorting: field ? [{ field, direction: "asc" }] : [] });
const toPage =
  (pageIndex: number) =>
  (state: State): State => ({ ...state, page: { ...state.page, pageIndex } });
const columns =
  (visibleFields: State["visibleFields"]) =>
  (state: State): State => ({ ...state, visibleFields });

function useSpyView({
  initial = emptyRawTableView,
  writes,
  metadataPending = false,
  renders = [],
}: {
  initial?: RawTableView;
  writes: RawTableView[];
  metadataPending?: boolean;
  renders?: string[];
}) {
  const [raw, setRaw] = useState(initial);
  renders.push(raw.search ?? "");
  const view = useTableViewState({
    config,
    base,
    store: spyStore(raw, writes, setRaw),
    parsed: metadataPending ? null : resolve(raw),
  });
  return { ...view, navigate: setRaw };
}

/** What the last committed render of an `Owner` saw, and the setter of its first committed render. */
type Probe = { kept?: Commit; committed: { search: string; blocked: boolean; sort: string; page: number }[] };
const newProbe = (): Probe => ({ committed: [] });
const last = (probe: Probe) => probe.committed.at(-1);

function useRecordCommits(probe: Probe, view: { state: State; blocked: boolean; commit: Commit }) {
  useEffect(() => {
    probe.kept ??= view.commit;
    probe.committed.push({
      search: view.state.filters.search,
      blocked: view.blocked,
      sort: view.state.sorting.map((rule) => rule.field).join(","),
      page: view.state.page.pageIndex,
    });
  });
}

function Gate({ when, promise }: { when: boolean; promise: Promise<void> }) {
  if (when) use(promise);
  return null;
}

/** Calls the kept setter once per site, and only once armed. */
function commitPhaseSites() {
  const calls: string[] = [];
  const fired = new Set<string>();
  const sites = {
    armed: false,
    kept: undefined as Commit | undefined,
    calls,
    fire(site: string, update: (state: State) => State) {
      if (!sites.armed || fired.has(site)) return;
      fired.add(site);
      calls.push(site);
      sites.kept?.(update);
    },
  };
  return sites;
}

/** A table owner whose raw view lives in its own state, like `useLocalTableView`. */
function Owner({
  initial,
  writes,
  probe,
  navigation,
  renders,
  children,
}: {
  initial: RawTableView;
  writes: RawTableView[];
  probe: Probe;
  navigation: { navigate?: (raw: RawTableView) => void };
  renders?: string[];
  children?: (view: { blocked: boolean; state: State }) => ReactNode;
}) {
  const [raw, setRaw] = useState(initial);
  navigation.navigate = setRaw;
  renders?.push(raw.search ?? "");
  const view = useTableViewState({ config, base, store: spyStore(raw, writes, setRaw), parsed: resolve(raw) });
  useRecordCommits(probe, view);
  return <>{children?.(view)}</>;
}

function renderOwner(initial: RawTableView, children?: (view: { blocked: boolean; state: State }) => ReactNode) {
  const writes: RawTableView[] = [];
  const probe = newProbe();
  const navigation: { navigate?: (raw: RawTableView) => void } = {};
  const utils = render(
    <Owner initial={initial} writes={writes} probe={probe} navigation={navigation}>
      {children}
    </Owner>,
  );
  const navigate = (raw: RawTableView) => act(() => navigation.navigate?.(raw));
  return { ...utils, writes, probe, navigate };
}

function queryClientWrapper({ children }: { children: ReactNode }) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: false } } }));
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
}

describe("useTableViewState", () => {
  describe("setters in one handler", () => {
    it("compose in order, as the toolbar reset does", () => {
      const writes: RawTableView[] = [];
      const { result } = renderHook(useSpyView, {
        initialProps: { writes, initial: rawView({ search: "a", sort: "score" }) },
      });
      act(() => result.current.commit(toPage(2)));
      expect(writes).toEqual([]);

      act(() => {
        const { commit } = result.current;
        commit(search(""));
        commit(sortBy(null));
        commit(columns(config.defaultColumns));
        commit(toPage(0));
      });

      expect(writes).toEqual([rawView({ sort: "score" }), rawView()]);
      expect(result.current.state).toEqual(base);
    });

    it("compose across a flushSync render in the same handler", () => {
      const writes: RawTableView[] = [];
      const renders: string[] = [];
      const { result } = renderHook(useSpyView, {
        initialProps: { writes, renders, initial: rawView({ search: "a" }) },
      });

      act(() => {
        const { commit } = result.current;
        const rendered = renders.length;
        flushSync(() => commit(search("b")));
        expect(renders.length).toBeGreaterThan(rendered);
        commit(sortBy("title"));
        commit(toPage(1));
      });

      expect(writes).toEqual([rawView({ search: "b" }), rawView({ search: "b", sort: "title" })]);
      expect(result.current.state).toMatchObject({
        filters: { search: "b" },
        sorting: [{ field: "title", direction: "asc" }],
        page: { pageIndex: 1 },
      });
    });

    it("write A, then B, then A again", () => {
      const writes: RawTableView[] = [];
      const { result } = renderHook(useSpyView, { initialProps: { writes, initial: rawView({ search: "a" }) } });

      act(() => {
        result.current.commit(search("b"));
        result.current.commit(search("a"));
      });

      expect(writes).toEqual([rawView({ search: "b" }), rawView({ search: "a" })]);
      expect(result.current.state.filters.search).toBe("a");
    });

    it("do not rewrite an accepted view for a page-only edit, nor write a view equal to the raw view", () => {
      const writes: RawTableView[] = [];
      const { result } = renderHook(useSpyView, { initialProps: { writes, initial: rawView({ search: "a" }) } });
      act(() => result.current.commit(search("a")));
      act(() => result.current.commit(toPage(1)));
      expect(writes).toEqual([]);

      act(() => {
        result.current.commit(search("b"));
        result.current.commit(toPage(3));
      });

      expect(writes).toEqual([rawView({ search: "b" })]);
      expect(result.current.state).toMatchObject({ filters: { search: "b" }, page: { pageIndex: 3 } });
    });
  });

  describe("a cleared seeded filter stays cleared", () => {
    const seeded = {
      search: "seed",
      expression: {
        kind: "comparison",
        field: "owner",
        operator: "contains",
        value: "Ada",
      } as FilterExpression<TestRecord>,
    };
    const options = {
      config,
      dataSource: { type: "client" as const, rows: [] },
      initialState: { filters: seeded },
    };

    it("with the local store", () => {
      const { result } = renderHook(() => useTableList(options), { wrapper: queryClientWrapper });
      expect(result.current.state.filters).toEqual(seeded);

      act(() => result.current.setFilters({ search: "", expression: null }));
      act(() => result.current.setSorting([{ field: "title", direction: "asc" }]));

      expect(result.current.state.filters).toEqual({ search: "", expression: null });
    });

    it("with the URL store", async () => {
      const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
      const { result } = renderHook(
        () => usePersistedTableList({ ...options, persistence: tableViewDescriptor(config, "discard") }),
        {
          wrapper: ({ children }) =>
            queryClientWrapper({
              children: (
                <NuqsTestingAdapter hasMemory onUrlUpdate={onUrlUpdate}>
                  {children}
                </NuqsTestingAdapter>
              ),
            }),
        },
      );

      act(() => result.current.setFilters({ search: "", expression: null }));
      expect(onUrlUpdate).not.toHaveBeenCalled();
      act(() => result.current.setSorting([{ field: "title", direction: "asc" }]));

      await waitFor(() => expect(onUrlUpdate.mock.lastCall?.[0].queryString).toBe("?records.sort=title"));
      expect(result.current.state.filters).toEqual({ search: "", expression: null });
    });
  });

  it("keeps an adopted state when the metadata goes pending or fails at the same raw view", () => {
    const writes: RawTableView[] = [];
    const initial = rawView({ search: "a", sort: "title" });
    const { result, rerender } = renderHook(useSpyView, {
      initialProps: { writes, initial, metadataPending: false },
    });
    const adopted = result.current.state;

    rerender({ writes, initial, metadataPending: true });

    expect(result.current.blocked).toBe(false);
    expect(result.current.state).toBe(adopted);
    act(() => result.current.commit(toPage(1)));
    expect(result.current.state.page.pageIndex).toBe(1);
    expect(writes).toEqual([]);
  });

  it("ignores a commit while blocked, without rendering, writing or replaying it once resolved", () => {
    const writes: RawTableView[] = [];
    const renders: string[] = [];
    const initial = rawView({ search: "a" });
    const { result, rerender } = renderHook(useSpyView, {
      initialProps: { writes, renders, initial, metadataPending: true },
    });
    expect(result.current.blocked).toBe(true);
    const rendered = renders.length;

    act(() => result.current.commit(search("edit")));
    expect(renders).toHaveLength(rendered);
    expect(writes).toEqual([]);

    rerender({ writes, renders, initial, metadataPending: false });
    expect(result.current.blocked).toBe(false);
    expect(result.current.state.filters.search).toBe("a");
    expect(writes).toEqual([]);
  });

  describe("a setter kept from before a navigation", () => {
    it("changes only what it sets against the new view", () => {
      const writes: RawTableView[] = [];
      const { result } = renderHook(useSpyView, { initialProps: { writes, initial: rawView({ search: "a" }) } });
      const kept = result.current.commit;
      act(() => result.current.navigate(rawView({ search: "b", sort: "score" })));

      act(() => kept(toPage(2)));
      act(() => kept(sortBy("title")));

      expect(writes).toEqual([rawView({ search: "b", sort: "title" })]);
      expect(result.current.state).toMatchObject({ filters: { search: "b" }, page: { pageIndex: 0 } });
    });

    it("is ignored after a navigation to a blocked view", () => {
      const writes: RawTableView[] = [];
      const { result } = renderHook(useSpyView, { initialProps: { writes, initial: rawView({ search: "a" }) } });
      const kept = result.current.commit;
      act(() => result.current.navigate(rawView({ search: blockedSearch })));

      act(() => kept(sortBy("title")));

      expect(writes).toEqual([]);
      expect(result.current.blocked).toBe(true);
      expect(result.current.state).toBe(base);
    });

    it("ignores a retained setter after the owner unmounts", () => {
      const writes: RawTableView[] = [];
      const { result, unmount } = renderHook(useSpyView, {
        initialProps: { writes, initial: rawView({ search: "a" }) },
      });
      const kept = result.current.commit;
      unmount();

      kept(sortBy("title"));
      kept(search("b"));

      expect(writes).toEqual([rawView({ search: "a", sort: "title" }), rawView({ search: "b", sort: "title" })]);
    });
  });

  describe("during the commit of a navigation from editable A to blocked B", () => {
    const a = rawView({ search: "a" });
    const b = rawView({ search: blockedSearch });

    it("ignores a descendant's ref attachment and layout effect setup", () => {
      const calls: string[] = [];
      const holder: { kept?: Commit } = {};
      function Mounted() {
        useLayoutEffect(() => {
          calls.push("layout setup");
          holder.kept?.(sortBy("title"));
        }, []);
        return (
          <div
            ref={() => {
              calls.push("ref attach");
              holder.kept?.(search("attached"));
            }}
          />
        );
      }
      const { writes, probe, navigate } = renderOwner(a, ({ blocked }) => (blocked ? <Mounted /> : null));
      holder.kept = probe.kept;

      navigate(b);

      expect(calls).toEqual(["ref attach", "layout setup"]);
      expect(writes).toEqual([]);
      expect(last(probe)).toMatchObject({ blocked: true, search: "" });
    });

    it("a removed descendant's layout effect cleanup and ref detach see A and write", () => {
      const calls: string[] = [];
      const holder: { kept?: Commit } = {};
      function Removed() {
        useLayoutEffect(
          () => () => {
            calls.push("layout cleanup");
            holder.kept?.(sortBy("title"));
          },
          [],
        );
        return (
          <div
            ref={() => () => {
              calls.push("ref detach");
              holder.kept?.(search("detached"));
            }}
          />
        );
      }
      const { writes, probe, navigate } = renderOwner(a, ({ blocked }) => (blocked ? null : <Removed />));
      holder.kept = probe.kept;

      navigate(b);

      expect(calls).toEqual(["layout cleanup", "ref detach"]);
      expect(writes).toEqual([rawView({ search: "a", sort: "title" }), rawView({ search: "detached", sort: "title" })]);
      expect(last(probe)).toMatchObject({ blocked: false, search: "detached", sort: "title" });
    });

    it("a removed descendant's passive effect cleanup sees B", () => {
      const holder: { kept?: Commit; called?: boolean } = {};
      function Removed() {
        useEffect(
          () => () => {
            holder.called = true;
            holder.kept?.(sortBy("title"));
          },
          [],
        );
        return null;
      }
      const { writes, probe, navigate } = renderOwner(a, ({ blocked }) => (blocked ? null : <Removed />));
      holder.kept = probe.kept;

      navigate(b);

      expect(holder.called).toBe(true);
      expect(writes).toEqual([]);
      expect(last(probe)).toMatchObject({ blocked: true });
    });
  });

  it("keeps an edit made while a sibling hides the table, and composes on it after the reveal", async () => {
    const suspension = Promise.withResolvers<void>();
    const sibling: { suspend?: () => void } = {};
    function Sibling() {
      const [waiting, setWaiting] = useState(false);
      sibling.suspend = () => setWaiting(true);
      if (waiting) use(suspension.promise);
      return null;
    }
    const writes: RawTableView[] = [];
    const probe = newProbe();
    render(
      <Suspense fallback={<p>{"Loading"}</p>}>
        <Owner initial={rawView({ search: "a" })} writes={writes} probe={probe} navigation={{}} />
        <Sibling />
      </Suspense>,
    );
    await act(async () => sibling.suspend?.());
    expect(screen.getByText("Loading")).toBeInTheDocument();

    await act(async () => probe.kept?.(search("hidden")));
    expect(screen.getByText("Loading")).toBeInTheDocument();
    await act(async () => suspension.resolve());
    expect(screen.queryByText("Loading")).not.toBeInTheDocument();
    expect(last(probe)).toMatchObject({ search: "hidden" });
    act(() => probe.kept?.(sortBy("title")));

    expect(writes).toEqual([rawView({ search: "hidden" }), rawView({ search: "hidden", sort: "title" })]);
    expect(last(probe)).toMatchObject({ search: "hidden", sort: "title" });
  });

  it("keeps an edit made while an Activity hides the table, and composes on it after the reveal", async () => {
    const writes: RawTableView[] = [];
    const probe = newProbe();
    const table = (mode: "visible" | "hidden") => (
      <Activity mode={mode}>
        <Owner initial={rawView({ search: "a" })} writes={writes} probe={probe} navigation={{}} />
      </Activity>
    );
    const { rerender } = render(table("visible"));
    rerender(table("hidden"));

    await act(async () => probe.kept?.(search("hidden")));
    rerender(table("visible"));
    expect(last(probe)).toMatchObject({ search: "hidden" });
    act(() => probe.kept?.(sortBy("title")));

    expect(writes).toEqual([rawView({ search: "hidden" }), rawView({ search: "hidden", sort: "title" })]);
    expect(last(probe)).toMatchObject({ search: "hidden", sort: "title" });
  });

  it("composes a handler's edit on a passive effect's edit from the previous render", () => {
    const fired = { done: false };
    function EditsOnMount({ commit }: { commit: Commit }) {
      useEffect(() => {
        if (fired.done) return;
        fired.done = true;
        commit(search("effect"));
      });
      return null;
    }
    const { writes, probe, rerender } = renderOwner(rawView({ search: "a" }));
    const kept = probe.kept as Commit;
    rerender(
      <Owner initial={rawView({ search: "a" })} writes={writes} probe={probe} navigation={{}}>
        {() => <EditsOnMount commit={kept} />}
      </Owner>,
    );

    act(() => kept(sortBy("title")));

    expect(writes).toEqual([rawView({ search: "effect" }), rawView({ search: "effect", sort: "title" })]);
    expect(last(probe)).toMatchObject({ search: "effect", sort: "title" });
  });

  it("composes the first-page reset on a debounced search committed from a timer", async () => {
    const writes: RawTableView[] = [];
    const { result } = renderHook(useSpyView, { initialProps: { writes, initial: rawView({ search: "a" }) } });
    act(() => result.current.commit(toPage(2)));
    const { commit, state } = result.current;
    const received: State[] = [];

    await act(
      () =>
        new Promise<void>((done) =>
          setTimeout(() => {
            commit(search("typed"));
            commit((current) => {
              received.push(current);
              return { ...current, page: { ...state.page, pageIndex: 0 } };
            });
            done();
          }, 0),
        ),
    );

    expect(received).toEqual([expect.objectContaining({ filters: expect.objectContaining({ search: "typed" }) })]);
    expect(writes).toEqual([rawView({ search: "typed" })]);
    expect(result.current.state).toMatchObject({ filters: { search: "typed" }, page: { pageIndex: 0 } });
  });

  describe("a render React does not commit", () => {
    it("does not reach the visible setter while a transition to another view is suspended", async () => {
      const writes: RawTableView[] = [];
      const renders: string[] = [];
      const probe = newProbe();
      const never = Promise.withResolvers<void>();
      const parent: { setStore?: (store: TableViewStore) => void } = {};
      function TransitionOwner({ store }: { store: TableViewStore }) {
        renders.push(store.raw.search ?? "");
        const view = useTableViewState({ config, base, store, parsed: resolve(store.raw) });
        useRecordCommits(probe, view);
        return <Gate when={view.state.filters.search === "b"} promise={never.promise} />;
      }
      function Parent() {
        const [store, setStore] = useState(() => {
          const apply = (next: RawTableView) => setStore(spyStore(next, writes, apply));
          return spyStore(rawView({ search: "a" }), writes, apply);
        });
        parent.setStore = setStore;
        return (
          <Suspense fallback={<p>{"Loading"}</p>}>
            <TransitionOwner store={store} />
          </Suspense>
        );
      }
      render(<Parent />);

      await act(async () => startTransition(() => parent.setStore?.(spyStore(rawView({ search: "b" }), writes))));
      expect(renders).toContain("b");
      expect(screen.queryByText("Loading")).not.toBeInTheDocument();
      expect(last(probe)).toMatchObject({ search: "a" });

      act(() => {
        probe.kept?.(sortBy("title"));
        expect(writes).toEqual([rawView({ search: "a", sort: "title" })]);
      });

      expect(screen.queryByText("Loading")).not.toBeInTheDocument();
      expect(last(probe)).toMatchObject({ search: "a", sort: "title" });
    });

    describe("leaves the last committed view to a setter while the hook's new view shows a fallback", () => {
      it("with a local store, so an edit writes over the committed view", async () => {
        const gate = Promise.withResolvers<void>();
        const writes: RawTableView[] = [];
        const renders: string[] = [];
        const probe = newProbe();
        const navigation: { navigate?: (raw: RawTableView) => void } = {};
        render(
          <Suspense fallback={<p>{"Loading"}</p>}>
            <Owner
              initial={rawView({ search: "a" })}
              writes={writes}
              probe={probe}
              navigation={navigation}
              renders={renders}
            >
              {({ state }) => <Gate when={state.filters.search === "b"} promise={gate.promise} />}
            </Owner>
          </Suspense>,
        );
        const committed = probe.committed.length;

        await act(async () => navigation.navigate?.(rawView({ search: "b" })));
        expect(screen.getByText("Loading")).toBeInTheDocument();
        expect(renders).toContain("b");
        expect(probe.committed).toHaveLength(committed);

        await act(async () => probe.kept?.(sortBy("title")));
        expect(writes).toEqual([rawView({ search: "a", sort: "title" })]);
        expect(screen.queryByText("Loading")).not.toBeInTheDocument();
        expect(last(probe)).toMatchObject({ search: "a", sort: "title" });

        act(() => probe.kept?.(toPage(1)));
        act(() => probe.kept?.(search("c")));
        expect(writes).toEqual([rawView({ search: "a", sort: "title" }), rawView({ search: "c", sort: "title" })]);
      });

      it("with a local store, so a page-only edit makes no write, and republishes B once revealed", async () => {
        const gate = Promise.withResolvers<void>();
        const writes: RawTableView[] = [];
        const probe = newProbe();
        const navigation: { navigate?: (raw: RawTableView) => void } = {};
        render(
          <Suspense fallback={<p>{"Loading"}</p>}>
            <Owner initial={rawView({ search: "a" })} writes={writes} probe={probe} navigation={navigation}>
              {({ state }) => <Gate when={state.filters.search === "b"} promise={gate.promise} />}
            </Owner>
          </Suspense>,
        );
        await act(async () => navigation.navigate?.(rawView({ search: "b" })));
        expect(screen.getByText("Loading")).toBeInTheDocument();

        await act(async () => probe.kept?.(toPage(2)));
        expect(writes).toEqual([]);

        await act(async () => gate.resolve());
        expect(screen.queryByText("Loading")).not.toBeInTheDocument();
        expect(last(probe)).toMatchObject({ search: "b", sort: "" });
        act(() => probe.kept?.(sortBy("title")));
        expect(writes).toEqual([rawView({ search: "b", sort: "title" })]);
      });

      describe("with a URL-shaped store navigated to B", () => {
        function renderUrlOwner() {
          let current = rawView({ search: "a", sort: "score" });
          const listeners = new Set<() => void>();
          const url = {
            get: () => current,
            set: (next: RawTableView) => {
              current = next;
              for (const listener of listeners) listener();
            },
            subscribe: (listener: () => void) => {
              listeners.add(listener);
              return () => listeners.delete(listener);
            },
          };
          const gate = Promise.withResolvers<void>();
          const writes: RawTableView[] = [];
          const renders: string[] = [];
          const probe = newProbe();
          function UrlOwner() {
            const raw = useSyncExternalStore(url.subscribe, url.get);
            renders.push(raw.search ?? "");
            const view = useTableViewState({
              config,
              base,
              store: spyStore(raw, writes, url.set, "url"),
              parsed: resolve(raw),
            });
            useRecordCommits(probe, view);
            return <Gate when={view.state.filters.search === "b"} promise={gate.promise} />;
          }
          render(
            <Suspense fallback={<p>{"Loading"}</p>}>
              <UrlOwner />
            </Suspense>,
          );
          return { url, gate, writes, renders, probe };
        }
        const b = rawView({ search: "b" });

        it("writes the committed view plus a search edit", async () => {
          const { url, writes, renders, probe } = renderUrlOwner();
          const committed = probe.committed.length;
          await act(async () => url.set(b));
          expect(screen.getByText("Loading")).toBeInTheDocument();
          expect(renders).toContain("b");
          expect(probe.committed).toHaveLength(committed);

          await act(async () => probe.kept?.(search("c")));

          expect(writes).toEqual([rawView({ search: "c", sort: "score" })]);
          expect(url.get()).toEqual(rawView({ search: "c", sort: "score" }));
        });

        it("makes no write for a page-only edit, and republishes B once revealed", async () => {
          const { url, gate, writes, probe } = renderUrlOwner();
          await act(async () => url.set(b));
          expect(screen.getByText("Loading")).toBeInTheDocument();

          await act(async () => probe.kept?.(toPage(2)));
          expect(writes).toEqual([]);
          expect(url.get()).toBe(b);

          await act(async () => gate.resolve());
          expect(screen.queryByText("Loading")).not.toBeInTheDocument();
          expect(last(probe)).toMatchObject({ search: "b", sort: "" });
          act(() => probe.kept?.(sortBy("title")));
          expect(writes).toEqual([rawView({ search: "b", sort: "title" })]);
        });
      });
    });
  });

  describe("descendants that stay mounted through a navigation from editable A to blocked B", () => {
    it("a re-running layout effect's cleanup sees A and writes; its setup sees B and is ignored", () => {
      const sites = commitPhaseSites();
      function Stays({ blocked }: { blocked: boolean }) {
        useLayoutEffect(() => {
          sites.fire("setup", search("setup"));
          return () => sites.fire("cleanup", sortBy("title"));
        }, [blocked]);
        return null;
      }
      const { writes, probe, navigate } = renderOwner(rawView({ search: "a" }), ({ blocked }) => (
        <Stays blocked={blocked} />
      ));
      sites.kept = probe.kept;
      sites.armed = true;

      navigate(rawView({ search: blockedSearch }));

      expect(sites.calls).toEqual(["cleanup", "setup"]);
      expect(writes).toEqual([rawView({ search: "a", sort: "title" })]);
      expect(last(probe)).toMatchObject({ blocked: false, search: "a", sort: "title" });
    });

    it("an inline callback ref's detach sees A and writes; its attach sees B and is ignored", () => {
      const sites = commitPhaseSites();
      const { writes, probe, navigate } = renderOwner(rawView({ search: "a" }), () => (
        <div
          ref={() => {
            sites.fire("attach", search("attached"));
            return () => sites.fire("detach", sortBy("title"));
          }}
        />
      ));
      sites.kept = probe.kept;
      sites.armed = true;

      navigate(rawView({ search: blockedSearch }));

      expect(sites.calls).toEqual(["detach", "attach"]);
      expect(writes).toEqual([rawView({ search: "a", sort: "title" })]);
      expect(last(probe)).toMatchObject({ blocked: false, search: "a", sort: "title" });
    });
  });

  it("mounts without writing under StrictMode, and composes edits through a retained setter", () => {
    const writes: RawTableView[] = [];
    const probe = newProbe();
    render(
      <StrictMode>
        <Owner initial={rawView({ search: "a" })} writes={writes} probe={probe} navigation={{}} />
      </StrictMode>,
    );
    expect(writes).toEqual([]);
    const kept = probe.kept as Commit;

    act(() => kept(search("b")));
    act(() => kept(sortBy("title")));

    expect(writes).toEqual([rawView({ search: "b" }), rawView({ search: "b", sort: "title" })]);
    expect(last(probe)).toMatchObject({ search: "b", sort: "title" });
  });
});
