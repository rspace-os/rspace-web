import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  Link,
  Outlet,
  RouterProvider,
} from "@tanstack/react-router";
import { act, render as renderElement, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsAdapter } from "nuqs/adapters/tanstack-router";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { type ReactNode, useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MemoryHistoryNuqsAdapter } from "@/__tests__/MemoryHistoryNuqsAdapter";
import { usePersistedTableList, useTableList } from "../hooks/useTableList";
import { type TableViewDescriptor, tableViewDescriptor } from "../persistence";
import { TableList } from "../TableList";
import { tableViewRouteOptions } from "../tableViewRoute";
import { config, records } from "./fixtures/tableList";

const recordsTable = tableViewDescriptor(config, "discard");
const firstTable = tableViewDescriptor(config, "discard", { parameterPrefix: "first", tableId: "first" });
const secondTable = tableViewDescriptor(config, "discard", { parameterPrefix: "second", tableId: "second" });
const storageKey = "rspace.tableList.records.view";
const searchLabel = "common:tableList.search.label";

function persistedView(
  overrides: Partial<Record<"search" | "where" | "columns" | "defaults" | "sort", string | null>>,
) {
  return JSON.stringify({ v: 1, search: null, where: null, columns: null, sort: null, ...overrides });
}

/** Client-row tables still use a query; each test gets its own client. */
const render = (ui: ReactNode) =>
  renderElement(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      {ui}
    </QueryClientProvider>,
  );
const columns = (fields: readonly string[]) => JSON.stringify({ fields });
const stored = (key = storageKey) => {
  const value = window.localStorage.getItem(key);
  return value === null ? null : JSON.parse(value);
};

function PersistedTable({ table = recordsTable, label }: { table?: TableViewDescriptor<"discard">; label?: string }) {
  const list = usePersistedTableList({
    config,
    dataSource: { type: "client", rows: records },
    persistence: table,
  });
  const content = <TableList {...list.tableProps} />;
  return label ? <section aria-label={label}>{content}</section> : content;
}

function TwoTables() {
  return (
    <>
      <PersistedTable table={firstTable} label="First table" />
      <PersistedTable table={secondTable} label="Second table" />
    </>
  );
}

/**
 * A memory router with a home page, a `/records` page that spreads the route helper, and a `/dashboard` page that
 * waits for `dashboardLoader`. `appAdapter` uses the nuqs adapter the app mounts instead of the story adapter.
 */
function renderRoute(
  url: string,
  {
    tables = [recordsTable],
    page = () => <PersistedTable />,
    dashboardLoader = () => Promise.resolve(),
    appAdapter = false,
  }: {
    tables?: TableViewDescriptor[];
    page?: () => ReactNode;
    dashboardLoader?: () => Promise<void>;
    appAdapter?: boolean;
  } = {},
) {
  const Adapter = appAdapter ? NuqsAdapter : MemoryHistoryNuqsAdapter;
  const rootRoute = createRootRoute({
    component: () => (
      <Adapter>
        <Outlet />
      </Adapter>
    ),
  });
  const home = createRoute({
    getParentRoute: () => rootRoute,
    path: "/",
    component: () => <Link to={"/records" as never}>{"Open records"}</Link>,
  });
  const recordsRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/records",
    ...tableViewRouteOptions(tables),
    component: page,
  });
  const dashboard = createRoute({
    getParentRoute: () => rootRoute,
    path: "/dashboard",
    loader: dashboardLoader,
    component: () => <h1>{"Dashboard"}</h1>,
  });
  const history = createMemoryHistory({ initialEntries: [url] });
  const router = createRouter({ routeTree: rootRoute.addChildren([home, recordsRoute, dashboard]), history });
  render(<RouterProvider router={router as never} />);
  return { router, history, search: () => new URLSearchParams(history.location.search) };
}

afterEach(() => {
  vi.restoreAllMocks();
  window.localStorage.clear();
});

describe("TableList URL view", () => {
  it("restores shared columns from memory history", async () => {
    renderRoute(`/records?records.q=Ada&records.where=owner%3D%3DAda&records.columns=${columns(["title", "score"])}`);

    expect(await screen.findByRole("columnheader", { name: "tableListExamples:fields.title" })).toBeVisible();
    expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Ada");
    expect(screen.getByRole("button", { name: "common:tableList.filters.applied" })).toBeVisible();
    expect(screen.queryByRole("columnheader", { name: "tableListExamples:fields.owner" })).not.toBeInTheDocument();
  });

  it("applies a later URL change to every feature without writing the previous view back", async () => {
    const { history } = renderRoute("/records");
    await screen.findByRole("columnheader", { name: "tableListExamples:fields.owner" });

    const view = {
      "records.q": "Ada",
      "records.where": "owner==Ada",
      "records.columns": columns(["title", "score"]),
      "records.sort": "-score",
    };
    act(() => history.push(`/records?${new URLSearchParams(view)}`));
    const replace = vi.spyOn(history, "replace");
    const push = vi.spyOn(history, "push");

    await waitFor(() => expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Ada"));
    expect(screen.getByRole("button", { name: "common:tableList.filters.applied" })).toBeVisible();
    expect(screen.queryByRole("columnheader", { name: "tableListExamples:fields.owner" })).not.toBeInTheDocument();
    expect(screen.getByRole("columnheader", { name: "tableListExamples:fields.score" })).toHaveAttribute(
      "aria-sort",
      "descending",
    );
    expect(replace).not.toHaveBeenCalled();
    expect(push).not.toHaveBeenCalled();
    expect(Object.fromEntries(new URLSearchParams(history.location.search))).toEqual(view);
  });

  it("invalidates a saved expression when a known runtime predicate is malformed", async () => {
    const runtimeField = {
      name: "customFields.SF104",
      labelKey: "customFields.SF104",
      label: "Hazard number",
      type: "number",
      list: {},
      form: false,
      capabilities: { sortable: false, filterOperators: ["greaterThanOrEqual"], supportsWildcards: false },
      origin: { kind: "runtimeField", groupLabelKey: "tableList.fieldGroups.customFields", namespace: "customFields" },
    } as const;
    const withKnownRuntimeField = {
      ...config,
      runtimeNamespaces: ["customFields"],
      fields: [...config.fields, runtimeField],
    } as unknown as typeof config;
    function Table() {
      const list = usePersistedTableList({
        config: withKnownRuntimeField,
        dataSource: { type: "client", rows: records },
        persistence: recordsTable,
      });
      return <TableList {...list.tableProps} />;
    }
    const params = new URLSearchParams({ "records.where": "owner==Ada;customFields.SF104=ge=not-a-number" });

    render(
      <NuqsTestingAdapter searchParams={params} hasMemory>
        <Table />
      </NuqsTestingAdapter>,
    );

    expect(await screen.findByRole("button", { name: "common:tableList.filters.noneApplied" })).toBeVisible();
  });

  it.each([
    {
      edit: "a header sort",
      act: async (user: ReturnType<typeof userEvent.setup>) => {
        const titleHeader = screen.getByRole("columnheader", { name: "tableListExamples:fields.title" });
        await user.click(within(titleHeader).getByRole("button", { name: "common:tableList.actions.sortBy" }));
      },
      parameter: ["records.sort", "title"],
      storedView: { sort: "title" },
    },
    {
      edit: "a toolbar search",
      act: async (user: ReturnType<typeof userEvent.setup>) => {
        await user.type(screen.getByRole("textbox", { name: searchLabel }), "Ada{Enter}");
      },
      parameter: ["records.q", "Ada"],
      storedView: { search: "Ada" },
    },
  ])(
    "keeps $edit made from page 2 and returns to page 1",
    async ({ act: edit, parameter: [key, value], storedView }) => {
      const user = userEvent.setup();
      const { search } = renderRoute("/records");
      await user.click(await screen.findByRole("button", { name: "common:tableList.actions.nextPage" }));
      expect(screen.getByRole("button", { name: "common:tableList.actions.previousPage" })).toBeEnabled();

      await edit(user);

      await waitFor(() => expect(search().get(key)).toBe(value));
      expect(screen.getByRole("button", { name: "common:tableList.actions.previousPage" })).toBeDisabled();
      await waitFor(() => expect(stored()).toMatchObject(storedView));
    },
  );

  it("drops a stale runtime field from a client table's URL view and keeps its valid siblings", async () => {
    const withRuntimeNamespace = { ...config, runtimeNamespaces: ["customFields"] } as typeof config;
    renderRoute(
      `/records?${new URLSearchParams({
        "records.where": "owner==Ada;customFields.SF999==x",
        "records.columns": columns(["title", "customFields.SF999"]),
      })}`,
      {
        page: () => {
          const list = usePersistedTableList({
            config: withRuntimeNamespace,
            dataSource: { type: "client", rows: records },
            persistence: recordsTable,
          });
          return <TableList {...list.tableProps} />;
        },
      },
    );

    expect(await screen.findByRole("columnheader", { name: "tableListExamples:fields.title" })).toBeVisible();
    expect(screen.queryByRole("columnheader", { name: "tableListExamples:fields.owner" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:tableList.filters.applied" })).toBeVisible();
    expect(screen.getAllByRole("row")).toHaveLength(3);
  });

  it("drops a pending search when the user leaves the table's page", async () => {
    const user = userEvent.setup();
    const { history } = renderRoute("/records", {
      page: () => {
        const list = usePersistedTableList({
          config,
          dataSource: { type: "client", rows: records },
          persistence: recordsTable,
        });
        return <TableList {...list.tableProps} debounceSearch />;
      },
    });
    await user.type(await screen.findByRole("textbox", { name: searchLabel }), "Ada");

    act(() => history.push("/"));
    await screen.findByRole("link", { name: "Open records" });
    await new Promise((resolve) => setTimeout(resolve, 500));

    expect(history.location.pathname).toBe("/");
    expect(history.location.search).toBe("");
    expect(stored()).toBeNull();
  });

  it.each([
    { adapter: "the app's nuqs adapter", appAdapter: true },
    { adapter: "the memory-history adapter", appAdapter: false },
  ])("keeps a pending search off the next page while that page loads, with $adapter", async ({ appAdapter }) => {
    const user = userEvent.setup();
    let finishLoading = () => {};
    const { history } = renderRoute("/records", {
      appAdapter,
      dashboardLoader: () => new Promise<void>((resolve) => (finishLoading = resolve)),
      page: () => {
        const list = usePersistedTableList({
          config,
          dataSource: { type: "client", rows: records },
          persistence: recordsTable,
        });
        return <TableList {...list.tableProps} debounceSearch />;
      },
    });
    await user.type(await screen.findByRole("textbox", { name: searchLabel }), "Ada");

    act(() => history.push("/dashboard"));
    await act(() => new Promise((resolve) => setTimeout(resolve, 500)));

    // The router keeps the records page rendered while the dashboard loads, so its search commit still runs.
    expect(screen.getByRole("textbox", { name: searchLabel })).toBeInTheDocument();
    expect(history.location.pathname).toBe("/dashboard");
    expect(history.location.search).toBe("");
    act(() => finishLoading());
    expect(await screen.findByRole("heading", { name: "Dashboard" })).toBeVisible();
    expect(history.location.search).toBe("");
    expect(stored()).toBeNull();
  });

  it("never touches the URL or storage for a local table", async () => {
    const user = userEvent.setup();
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    function LocalTable() {
      const list = useTableList({ config, dataSource: { type: "client", rows: records } });
      return <TableList {...list.tableProps} />;
    }
    render(
      <NuqsTestingAdapter hasMemory onUrlUpdate={onUrlUpdate}>
        <LocalTable />
      </NuqsTestingAdapter>,
    );

    await user.type(screen.getByRole("textbox", { name: searchLabel }), "Ada{Enter}");

    expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Ada");
    expect(onUrlUpdate).not.toHaveBeenCalled();
    expect(window.localStorage.length).toBe(0);
  });

  it("follows a persistence identity change on a mounted caller", async () => {
    function Switching() {
      const [table, setTable] = useState(firstTable);
      const list = usePersistedTableList({
        config,
        dataSource: { type: "client", rows: records },
        persistence: table,
      });
      return (
        <>
          <button type="button" onClick={() => setTable(secondTable)}>
            {"Switch"}
          </button>
          <TableList {...list.tableProps} />
        </>
      );
    }
    const user = userEvent.setup();
    render(
      <NuqsTestingAdapter searchParams="?first.q=Ada&second.q=Grace" hasMemory>
        <Switching />
      </NuqsTestingAdapter>,
    );
    expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Ada");

    await user.click(screen.getByRole("button", { name: "Switch" }));

    expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Grace");
  });
});

describe("TableList route storage", () => {
  it("restores a stored view on enter, then follows Back and Forward within the route", async () => {
    window.localStorage.setItem(
      storageKey,
      persistedView({ search: "Ada", columns: columns(["title", "score"]), defaults: columns(config.defaultColumns) }),
    );
    const { history, search } = renderRoute("/records");

    expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue("Ada");
    expect(search().get("records.q")).toBe("Ada");
    expect(screen.queryByRole("columnheader", { name: "tableListExamples:fields.owner" })).not.toBeInTheDocument();

    act(() => history.push("/records?records.q=Grace"));
    await waitFor(() => expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Grace"));
    await waitFor(() => expect(stored()).toMatchObject({ search: "Grace", columns: null }));

    act(() => history.back());
    await waitFor(() => expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Ada"));
    act(() => history.forward());
    await waitFor(() => expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("Grace"));
  });

  it("clears the last filter and resets columns from a restored view to an empty URL and storage", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(
      storageKey,
      persistedView({ search: "Ada", columns: columns(["title", "score"]), defaults: columns(config.defaultColumns) }),
    );
    const { search } = renderRoute("/records");
    expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue("Ada");

    await user.click(screen.getByRole("button", { name: "common:tableList.search.clear" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.columns.customised" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.resetColumns" }));

    await waitFor(() => expect([...search().keys()]).toEqual([]));
    await waitFor(() => expect(stored()).toBeNull());
    expect(screen.getByRole("textbox", { name: searchLabel })).toHaveValue("");
    expect(screen.getByRole("columnheader", { name: "tableListExamples:fields.owner" })).toBeVisible();
  });

  it("does not restore on a hover preload, then restores on the navigation that follows", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(storageKey, persistedView({ search: "Ada" }));
    const { router, history } = renderRoute("/");
    const link = await screen.findByRole("link", { name: "Open records" });

    await act(() => router.preloadRoute({ to: "/records" } as never));
    expect(history.location.pathname).toBe("/");
    expect(stored()).toMatchObject({ search: "Ada" });

    await user.click(link);
    expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue("Ada");
    expect(new URLSearchParams(history.location.search).get("records.q")).toBe("Ada");
  });

  it("restores two tables in one redirect, keeping an unrelated key, the fragment and history state", async () => {
    window.localStorage.setItem("rspace.tableList.first.view", persistedView({ search: "Ada" }));
    window.localStorage.setItem("rspace.tableList.second.view", persistedView({ search: "Grace" }));
    const { history } = renderRoute("/", { tables: [firstTable, secondTable], page: TwoTables });
    await screen.findByRole("link", { name: "Open records" });
    const replace = vi.spyOn(history, "replace");

    act(() => history.push("/records?tab=mine#notes", { from: "test" } as never));
    const search = (table: string) =>
      within(screen.getByRole("region", { name: table })).getByRole("textbox", { name: searchLabel });

    await waitFor(() => expect(search("First table")).toHaveValue("Ada"));
    expect(search("Second table")).toHaveValue("Grace");
    expect(replace).toHaveBeenCalledOnce();
    expect(history.location.hash).toBe("#notes");
    expect(history.location.state).toMatchObject({ from: "test" });
    expect(Object.fromEntries(new URLSearchParams(history.location.search))).toEqual({
      tab: "mine",
      "first.q": "Ada",
      "second.q": "Grace",
    });
  });

  it("keeps table B's parameters and an unrelated key when table A changes", async () => {
    const user = userEvent.setup();
    const { search } = renderRoute("/records?tab=mine&second.q=Grace", {
      tables: [firstTable, secondTable],
      page: TwoTables,
    });
    const firstSearch = within(await screen.findByRole("region", { name: "First table" })).getByRole("textbox", {
      name: searchLabel,
    });

    await user.type(firstSearch, "Ada{Enter}");

    await waitFor(() => expect(search().get("first.q")).toBe("Ada"));
    expect(search().get("second.q")).toBe("Grace");
    expect(search().get("tab")).toBe("mine");
    expect(stored("rspace.tableList.second.view")).toMatchObject({ search: "Grace" });
  });

  // Router JSON-decodes `[1,2]` to an array, which nuqs reads as its first value: storage keeps what the table shows.
  it.each([
    ["true", "true"],
    ["123", "123"],
    ["[1,2]", "1"],
  ])(
    "round-trips the shared search term %s, shown as %s, and a column selection through storage",
    async (shared, term) => {
      const visible = columns(["title", "score"]);
      const { history, search } = renderRoute(
        `/records?${new URLSearchParams({ "records.q": shared, "records.columns": visible })}`,
      );
      expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue(term);
      await waitFor(() => expect(stored()).toMatchObject({ search: term, columns: visible }));

      act(() => history.push("/"));
      await screen.findByRole("link", { name: "Open records" });
      act(() => history.push("/records"));

      expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue(term);
      expect(search().get("records.q")).toBe(term);
      expect(screen.queryByRole("columnheader", { name: "tableListExamples:fields.owner" })).not.toBeInTheDocument();
    },
  );

  it("keeps a cleared default sort when the page is reopened without table parameters", async () => {
    const user = userEvent.setup();
    const { history, search } = renderRoute("/records");
    await user.click(await screen.findByRole("button", { name: "common:tableList.sorting.applied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.removeSort" }));
    await waitFor(() => expect(search().get("records.sort")).toBe(""));
    await waitFor(() => expect(stored()).toMatchObject({ sort: "" }));

    act(() => history.push("/"));
    await screen.findByRole("link", { name: "Open records" });
    act(() => history.push("/records"));

    await waitFor(() => expect(search().get("records.sort")).toBe(""));
    expect(screen.getByRole("button", { name: "common:tableList.toolbar.sorting" })).toBeVisible();
  });

  it("removes the stored view for unparseable URL parameters", async () => {
    window.localStorage.setItem(storageKey, persistedView({ search: "Ada" }));
    renderRoute("/records?records.where=not%20valid%20rsql");

    await screen.findByRole("textbox", { name: searchLabel });
    await waitFor(() => expect(stored()).toBeNull());
  });

  it("removes an all-empty stored view without redirecting", async () => {
    window.localStorage.setItem(storageKey, persistedView({ search: "" }));
    const { history } = renderRoute("/records");

    expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue("");
    expect(history.location.search).toBe("");
    expect(stored()).toBeNull();
  });

  it("does not redirect for an empty URL value, removes the stored view and keeps the value", async () => {
    window.localStorage.setItem(storageKey, persistedView({ search: "Ada" }));
    const { history } = renderRoute("/records?records.q=");

    expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue("");
    await waitFor(() => expect(stored()).toBeNull());
    expect(history.location.search).toBe("?records.q=");
  });

  it.each([
    { label: "malformed storage", value: "not-json" },
    {
      label: "a stored view whose filter is not RSQL",
      value: persistedView({ search: "Ada", where: "not valid rsql" }),
    },
  ])("neither restores nor keeps $label, and shows the defaults", async ({ value }) => {
    window.localStorage.setItem(storageKey, value);
    const { history } = renderRoute("/records");

    expect(await screen.findByRole("textbox", { name: searchLabel })).toHaveValue("");
    expect(history.location.search).toBe("");
    expect(stored()).toBeNull();
  });

  it("restores only the table whose view the URL lacks", async () => {
    window.localStorage.setItem("rspace.tableList.first.view", persistedView({ search: "Zed" }));
    window.localStorage.setItem("rspace.tableList.second.view", persistedView({ search: "Grace" }));
    const { history } = renderRoute("/records?first.q=Ada", { tables: [firstTable, secondTable], page: TwoTables });
    const search = (table: string) =>
      within(screen.getByRole("region", { name: table })).getByRole("textbox", { name: searchLabel });

    await waitFor(() => expect(search("Second table")).toHaveValue("Grace"));
    expect(search("First table")).toHaveValue("Ada");
    expect(Object.fromEntries(new URLSearchParams(history.location.search))).toEqual({
      "first.q": "Ada",
      "second.q": "Grace",
    });
  });

  it("ignores storage failures", async () => {
    const fail = () => {
      throw new Error("storage unavailable");
    };
    const storage = {
      clear: vi.fn(),
      getItem: vi.fn(fail),
      key: vi.fn(() => null),
      length: 0,
      removeItem: vi.fn(fail),
      setItem: vi.fn(fail),
    } satisfies Storage;
    vi.spyOn(window, "localStorage", "get").mockReturnValue(storage);
    const user = userEvent.setup();
    renderRoute("/records");

    const search = await screen.findByRole("textbox", { name: searchLabel });
    await user.type(search, "Ada{Enter}");

    expect(search).toHaveValue("Ada");
    expect(storage.getItem).toHaveBeenCalled();
    await waitFor(() => expect(storage.setItem).toHaveBeenCalled());
  });
});
