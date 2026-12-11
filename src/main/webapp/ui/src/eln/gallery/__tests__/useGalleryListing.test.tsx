import { afterEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { act, render, renderHook, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import React from "react";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import axios from "@/common/axios";
import AlertContext from "@/stores/contexts/Alert";
import * as FetchingData from "../../../util/fetchingData";
import {
  Description,
  dummyId,
  Filestore,
  type GalleryFile,
  LocalGalleryFile,
  RemoteFile,
  useGalleryListing,
} from "../useGalleryListing";
import { GallerySelection, useGallerySelection } from "../useGallerySelection";
import page1 from "./getUploadedFiles_1.json";

import page2 from "./getUploadedFiles_2.json";

const mockAxios = new MockAdapter(axios);
afterEach(() => {
  mockAxios.reset();
});

function WrapperComponent() {
  const listingOf = React.useMemo(
    () => ({
      tag: "section" as const,
      section: "Images" as const,
      path: [],
    }),
    [],
  );
  const { galleryListing, refreshListing } = useGalleryListing({
    listingOf,
    searchTerm: "",
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });
  return FetchingData.match(galleryListing, {
    loading: () => "loading",
    error: () => "error",
    success: (listing) => {
      if (listing.tag === "empty") {
        return listing.reason;
      }
      return (
        <div>
          {`There are ${listing.list.length} results.`}
          {listing.loadMore
            .map((loadMore) => (
              // biome-ignore lint/a11y/useButtonType: initial biome migration
              <button key={null} onClick={() => void loadMore()}>
                {"Load more"}
              </button>
            ))
            .orElse(null)}
          {/** biome-ignore lint/a11y/useButtonType: initial biome migration */}
          <button
            onClick={() => {
              void refreshListing();
            }}
          >
            {"Refresh"}
          </button>
        </div>
      );
    },
  });
}

/**
 * Asks for the next page in the same commit as a search reloads the listing.
 */
function LoadMoreDuringReloadWrapper() {
  const listingOf = React.useMemo(() => ({ tag: "section" as const, section: "Images" as const, path: [] }), []);
  const [searchTerm, setSearchTerm] = React.useState("");
  const { galleryListing, refreshListing } = useGalleryListing({
    listingOf,
    searchTerm,
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });
  const listing = FetchingData.getSuccessValue(galleryListing).orElse(null);
  React.useEffect(() => {
    if (searchTerm !== "new" || listing === null || listing.tag === "empty") return;
    listing.loadMore.do((loadMore) => void loadMore());
  }, [searchTerm]);
  return (
    <>
      {/** biome-ignore lint/a11y/useButtonType: matches the wrappers above */}
      <button onClick={() => setSearchTerm("new")}>{listing === null ? "loading" : "Search"}</button>
      {/** biome-ignore lint/a11y/useButtonType: matches the wrappers above */}
      <button onClick={() => void refreshListing()}>{"Refresh"}</button>
    </>
  );
}

function OwnerFieldsWrapper() {
  const listingOf = React.useMemo(
    () => ({
      tag: "section" as const,
      section: "Images" as const,
      path: [],
    }),
    [],
  );
  const { galleryListing } = useGalleryListing({
    listingOf,
    searchTerm: "",
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });

  return FetchingData.match(galleryListing, {
    loading: () => "loading",
    error: () => "error",
    success: (listing) => {
      if (listing.tag !== "list") return listing.reason;
      const [file] = listing.list as Array<GalleryFile>;
      return (
        <div>
          <span data-testid="owner-id">{String(file.ownerId)}</span>
          <span data-testid="owner-name">{file.ownerName}</span>
          <span data-testid="owner-username">{String(file.ownerUsername)}</span>
          <span data-testid="is-shared-folder">{String(file.isSharedFolder)}</span>
        </div>
      );
    },
  });
}
describe("useGalleryListing", () => {
  test("Load more button should disappear on last page", async () => {
    const user = userEvent.setup();
    /*
     * The asymmetricMatch thing here is to match the URLSearchParams.
     * Ideally, we would be able to use expect.objectContaining, but
     * URLSearchParams isn't an object, its an instance of a class.
     * Therefore, we have to use a custom asymmetric matcher.
     * Rather than copy and paste this code, write a re-usable matcher for
     * URLSearchParams.
     */
    mockAxios
      .onGet("/gallery/getUploadedFiles", {
        params: {
          asymmetricMatch: (params: URLSearchParams) => params.get("pageNumber") === "0",
        },
      })
      .reply(200, page1)
      .onGet("/gallery/getUploadedFiles", {
        params: {
          asymmetricMatch: (params: URLSearchParams) => params.get("pageNumber") === "1",
        },
      })

      .reply(200, page2);

    render(<WrapperComponent />);
    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Load more" })).toBeVisible();
    });

    await user.click(screen.getByRole("button", { name: "Load more" }));
    await waitFor(() => {
      expect(screen.queryByRole("button", { name: "Load more" })).not.toBeInTheDocument();
    });
    const getUploadedFilesCalls = mockAxios.history.get.filter(({ url }) => /getUploadedFiles/.test(url ?? ""));
    const firstPageParams = getUploadedFilesCalls[0].params as URLSearchParams;
    const secondPageParams = getUploadedFilesCalls[1].params as URLSearchParams;
    expect(getUploadedFilesCalls.length).toBe(2);
    expect(firstPageParams.get("pageNumber")).toBe("0");
    expect(secondPageParams.get("pageNumber")).toBe("1");
  });

  test("a refresh that leaves fewer pages does not fetch the dropped page again", async () => {
    const user = userEvent.setup();
    let totalPages = 2;
    mockAxios.onGet("/gallery/getUploadedFiles").reply(({ params }) => {
      const fixture = (params as URLSearchParams).get("pageNumber") === "0" ? page1 : page2;
      return [200, { ...fixture, data: { ...fixture.data, items: { ...fixture.data.items, totalPages } } }];
    });
    const uploadedFilesCalls = () => mockAxios.history.get.filter(({ url }) => /getUploadedFiles/.test(url ?? ""));

    render(<WrapperComponent />);
    await user.click(await screen.findByRole("button", { name: "Load more" }));
    await waitFor(() => {
      expect(screen.queryByRole("button", { name: "Load more" })).not.toBeInTheDocument();
    });

    // files were deleted, so the folder now fits on one page
    totalPages = 1;
    await user.click(screen.getByRole("button", { name: "Refresh" }));
    await waitFor(() => {
      expect(uploadedFilesCalls()).toHaveLength(4);
    });
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(uploadedFilesCalls()).toHaveLength(4);
  });

  test("a next page asked for during a reload waits for the new first page", async () => {
    const user = userEvent.setup();
    const { promise: newFirstPage, resolve: releaseNewFirstPage } = Promise.withResolvers<void>();
    mockAxios.onGet("/gallery/getUploadedFiles").reply(async ({ params }) => {
      const search = params as URLSearchParams;
      const isFirstPage = search.get("pageNumber") === "0";
      if (isFirstPage && search.get("name") === "new") await newFirstPage;
      return [200, isFirstPage ? page1 : page2];
    });
    const requestedPages = (name: string) =>
      mockAxios.history.get
        .map(({ params }) => params as URLSearchParams)
        .filter((params) => params.get("name") === name)
        .map((params) => params.get("pageNumber"));

    render(<LoadMoreDuringReloadWrapper />);
    await user.click(await screen.findByRole("button", { name: "Search" }));

    await waitFor(() => {
      expect(requestedPages("new")).toEqual(["0"]);
    });
    await new Promise((resolve) => setTimeout(resolve, 100));
    // fetched alongside page 0, page 1 could land first and then be replaced by it
    expect(requestedPages("new")).toEqual(["0"]);

    releaseNewFirstPage();
    await waitFor(() => {
      expect(requestedPages("new")).toEqual(["0", "1"]);
    });
  });

  test.each([
    { newListing: "fails to load", firstPage: (): [number, unknown] => [500, {}] },
    {
      newListing: "has only one page",
      firstPage: (): [number, unknown] => [
        200,
        { ...page1, data: { ...page1.data, items: { ...page1.data.items, totalPages: 1 } } },
      ],
    },
  ])("a next page asked for during a reload is dropped when the new listing $newListing", async ({ firstPage }) => {
    const user = userEvent.setup();
    const restoreConsole = silenceConsole(["error"], ["Request failed with status code 500"]);
    try {
      let newFirstPage = firstPage;
      mockAxios.onGet("/gallery/getUploadedFiles").reply(({ params }) => {
        const search = params as URLSearchParams;
        if (search.get("name") === "new" && search.get("pageNumber") === "0") return newFirstPage();
        return [200, search.get("pageNumber") === "0" ? page1 : page2];
      });
      const requestedPages = (name: string) =>
        mockAxios.history.get
          .map(({ params }) => params as URLSearchParams)
          .filter((params) => params.get("name") === name)
          .map((params) => params.get("pageNumber"));

      render(<LoadMoreDuringReloadWrapper />);
      await user.click(await screen.findByRole("button", { name: "Search" }));

      await waitFor(() => {
        expect(requestedPages("new")).toEqual(["0"]);
      });
      await new Promise((resolve) => setTimeout(resolve, 100));
      expect(requestedPages("new")).toEqual(["0"]);

      // files were added, so a refresh now finds a second page; it still waits for Load more
      newFirstPage = () => [200, page1];
      await user.click(screen.getByRole("button", { name: "Refresh" }));
      await waitFor(() => {
        expect(requestedPages("new")).toEqual(["0", "0"]);
      });
      await new Promise((resolve) => setTimeout(resolve, 100));
      expect(requestedPages("new")).toEqual(["0", "0"]);
    } finally {
      restoreConsole();
    }
  });

  test("null and missing owner fields should fall back safely", async () => {
    mockAxios.onGet("/gallery/getUploadedFiles").reply(200, {
      data: {
        parentId: 1,
        items: {
          totalHits: 1,
          totalPages: 1,
          results: [
            {
              id: 3,
              oid: { idString: "SD3" },
              name: "My Snippet",
              ownerId: null,
              ownerFullName: null,
              ownerUsername: null,
              description: null,
              creationDate: 1672531200,
              modificationDate: 1672531200,
              type: "Snippet",
              sharedFolder: null,
              systemFolder: null,
              extension: "txt",
              thumbnailId: null,
              size: 512,
              version: 1,
              originalImageOid: { idString: "SD3" },
            },
          ],
        },
      },
      error: null,
      success: true,
      errorMsg: null,
    });

    render(<OwnerFieldsWrapper />);

    await waitFor(() => {
      expect(screen.getByTestId("owner-id")).toHaveTextContent("null");
    });

    expect(screen.getByTestId("owner-name")).toHaveTextContent("gallery:unknownOwner");
    expect(screen.getByTestId("owner-username")).toHaveTextContent("null");
    expect(screen.getByTestId("is-shared-folder")).toHaveTextContent("false");
  });
});

function FilestoresListing({ withoutCreateMenu }: { withoutCreateMenu?: boolean }) {
  const listingOf = React.useMemo(() => ({ tag: "section" as const, section: "NetworkFiles" as const, path: [] }), []);
  const { galleryListing } = useGalleryListing({
    listingOf,
    searchTerm: "",
    sortOrder: "DESC",
    orderBy: "modificationDate",
    withoutCreateMenu,
  });
  return FetchingData.match(galleryListing, {
    loading: () => "loading",
    error: () => "error",
    success: (listing) => (listing.tag === "empty" ? listing.reason : "list"),
  });
}

describe("an empty Filestores section", () => {
  test.each([
    ["points to the Create menu beside it", undefined, "gallery:listing.empty.addFilestore"],
    ["points to the Gallery when the Create menu is hidden", true, "gallery:listing.empty.addFilestoreInGallery"],
  ])("%s", async (_label, withoutCreateMenu, hint) => {
    mockAxios.onGet(/gallery\/filestores$/).reply(200, []);

    render(<FilestoresListing withoutCreateMenu={withoutCreateMenu} />);

    expect(await screen.findByText(hint)).toBeInTheDocument();
  });
});

const LINKED_ID = 77;

function listingPage(pageNumber: number, ids: number[], totalPages = 4) {
  return {
    data: {
      parentId: 1,
      items: {
        pageNumber,
        hitsPerPage: 19,
        totalPages,
        totalHits: totalPages * 19,
        results: ids.map((id) => ({
          ...page1.data.items.results[0],
          id,
          oid: { idString: `GL${id}` },
          name: `image-${id}.png`,
        })),
      },
    },
  };
}

function mockListing(
  respond: (pageNumber: number, params: URLSearchParams) => [number, unknown] | Promise<[number, unknown]>,
) {
  mockAxios.onGet("/gallery/getUploadedFiles").reply(({ params }) => {
    const search = params as URLSearchParams;
    return respond(Number(search.get("pageNumber")), search);
  });
}

function defaultPage(pageNumber: number, params: URLSearchParams): [number, unknown] {
  return params.has("pageContaining")
    ? [200, listingPage(1, [LINKED_ID])]
    : [200, listingPage(pageNumber, [pageNumber])];
}

function listingRequests() {
  return mockAxios.history.get
    .filter(({ url }) => url === "/gallery/getUploadedFiles")
    .map(({ params }) => {
      const search = params as URLSearchParams;
      return [Number(search.get("pageNumber")), search.get("pageContaining"), search.get("sortOrder")];
    });
}

type ListingProps = {
  sortOrder: "ASC" | "DESC";
  section?: "Images" | "NetworkFiles";
  pageContaining?: number;
};

const linkedListing: ListingProps = { sortOrder: "DESC", pageContaining: LINKED_ID };

function renderListing(initialProps: ListingProps = linkedListing) {
  const addAlert = vi.fn();
  const hook = renderHook(
    ({ sortOrder, section = "Images", pageContaining }: ListingProps) => {
      const listingOf = React.useMemo(() => ({ tag: "section" as const, section, path: [] }), [section]);
      const selection = useGallerySelection();
      return {
        ...useGalleryListing({ listingOf, searchTerm: "", sortOrder, orderBy: "modificationDate", pageContaining }),
        selection,
      };
    },
    {
      initialProps,
      wrapper: ({ children }) => (
        <AlertContext.Provider value={{ addAlert, removeAlert: () => {} }}>
          <GallerySelection>{children}</GallerySelection>
        </AlertContext.Provider>
      ),
    },
  );

  function settledListing() {
    return FetchingData.getSuccessValue(hook.result.current.galleryListing).elseThrow();
  }

  function files() {
    const listing = settledListing();
    if (listing.tag !== "list") throw new Error("Expected gallery files");
    return listing;
  }

  return {
    ...hook,
    addAlert,
    files,
    settledListing,
    ids: () => files().list.map(({ id }) => id),
    loadMore: () =>
      act(() =>
        files().loadMore.orElseGet(() => {
          throw new Error("Missing Load more");
        })(),
      ),
    loadPrevious: () =>
      act(() =>
        files().loadPrevious.orElseGet(() => {
          throw new Error("Missing Show earlier items");
        })(),
      ),
    refresh: () => act(() => hook.result.current.refreshListing()),
    waitForFiles: () =>
      waitFor(() =>
        expect(hook.result.current.galleryListing).toMatchObject({
          tag: "success",
          value: { tag: "list", refreshing: false },
        }),
      ),
  };
}

describe("linked Gallery listing", () => {
  test("opens at the returned page, appends the next page and prepends down to page zero", async () => {
    mockListing(defaultPage);
    const gallery = renderListing();
    await gallery.waitForFiles();

    expect(gallery.ids()).toEqual([LINKED_ID]);
    expect(gallery.files().firstItemIndex).toBe(19);
    await gallery.loadMore();
    expect(gallery.ids()).toEqual([LINKED_ID, 2]);
    await gallery.loadPrevious();
    expect(gallery.ids()).toEqual([0, LINKED_ID, 2]);
    expect(gallery.files().firstItemIndex).toBe(0);
    expect(gallery.files().loadPrevious.isEmpty()).toBe(true);
    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [2, null, "DESC"],
      [0, null, "DESC"],
    ]);
  });

  test("consumes the jump on success and a changed target alone never reloads", async () => {
    mockListing(defaultPage);
    const gallery = renderListing();
    await gallery.waitForFiles();

    await act(async () => gallery.rerender({ ...linkedListing, pageContaining: 88 }));
    expect(listingRequests()).toEqual([[0, "77", "DESC"]]);

    gallery.rerender(linkedListing);
    gallery.rerender({ ...linkedListing, sortOrder: "ASC" });
    await gallery.waitForFiles();

    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [0, null, "ASC"],
    ]);
    expect(gallery.ids()).toEqual([0]);
  });

  test("an identical reload retries a pending jump and drops the stale response", async () => {
    const stale = Promise.withResolvers<void>();
    let initial = true;
    mockListing(async () => {
      if (initial) {
        initial = false;
        await stale.promise;
        return [200, listingPage(3, [300])];
      }
      return [200, listingPage(1, [LINKED_ID])];
    });
    const listingOf = { tag: "section" as const, section: "Images" as const, path: [] };
    const { result, rerender } = renderHook(
      (of) =>
        useGalleryListing({
          listingOf: of,
          searchTerm: "",
          sortOrder: "DESC",
          orderBy: "name",
          pageContaining: LINKED_ID,
        }),
      { initialProps: listingOf },
    );
    await waitFor(() => expect(listingRequests()).toHaveLength(1));

    rerender({ ...listingOf });
    await waitFor(() => expect(result.current.galleryListing.tag).toBe("success"));
    await act(async () => stale.resolve());

    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [0, "77", "DESC"],
    ]);
    expect(result.current.galleryListing).toMatchObject({ value: { list: [{ id: LINKED_ID }], firstItemIndex: 19 } });
  });

  test("drops a slow initial response after the sorted listing commits", async () => {
    const slow = Promise.withResolvers<void>();
    mockListing(async (_page, params) => {
      if (params.get("sortOrder") === "DESC") {
        await slow.promise;
        return [200, listingPage(3, [300], 4)];
      }
      return [200, listingPage(1, [LINKED_ID], 2)];
    });
    const gallery = renderListing();
    await waitFor(() => expect(listingRequests()).toHaveLength(1));
    gallery.rerender({ ...linkedListing, sortOrder: "ASC" });
    await gallery.waitForFiles();

    await act(async () => slow.resolve());

    expect(gallery.ids()).toEqual([LINKED_ID]);
    expect(gallery.files().firstItemIndex).toBe(19);
    expect(gallery.files().loadMore.isEmpty()).toBe(true);
    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [0, "77", "ASC"],
    ]);
  });

  test.each([
    { failure: "HTTP failure", response: [500, {}] as [number, unknown], retry: "reload" },
    {
      failure: "error envelope",
      response: [200, { exceptionMessage: "Listing failed" }] as [number, unknown],
      retry: "reload",
    },
    {
      failure: "error envelope",
      response: [200, { exceptionMessage: "Listing failed" }] as [number, unknown],
      retry: "refresh",
    },
  ])("retries a jump after $failure by $retry", async ({ response, retry }) => {
    const restoreConsole = silenceConsole(["error"], ["Request failed with status code 500", "Listing failed"]);
    try {
      let fail = true;
      mockListing((page, params) => (fail ? response : defaultPage(page, params)));
      const gallery = renderListing();
      await waitFor(() => expect(gallery.result.current.galleryListing).toMatchObject({ value: { tag: "empty" } }));
      expect(gallery.addAlert).toHaveBeenCalledTimes(1);

      fail = false;
      if (retry === "refresh") await gallery.refresh();
      else gallery.rerender({ ...linkedListing, sortOrder: "ASC" });
      await gallery.waitForFiles();

      expect(gallery.ids()).toEqual([LINKED_ID]);
      expect(listingRequests().map(([, target]) => target)).toEqual(["77", "77"]);
    } finally {
      restoreConsole();
    }
  });

  test("refreshes only the visible page window and clamps its upper bound after responses settle", async () => {
    const pending = Promise.withResolvers<void>();
    let refresh = false;
    mockListing(async (page, params) => {
      if (!refresh) return defaultPage(page, params);
      if (page === 2) await pending.promise;
      return [200, listingPage(page, page === 1 ? [100] : [], 2)];
    });
    const gallery = renderListing();
    await gallery.waitForFiles();
    await gallery.loadMore();

    refresh = true;
    await gallery.refresh();
    await waitFor(() => expect(listingRequests()).toHaveLength(4));
    expect(listingRequests().slice(2)).toEqual([
      [1, null, "DESC"],
      [2, null, "DESC"],
    ]);
    expect(gallery.files()).toMatchObject({ firstItemIndex: 19, refreshing: true, totalHits: 76 });
    expect(gallery.files().loadMore.isEmpty()).toBe(false);
    expect(gallery.ids()).toEqual([LINKED_ID, 2]);

    await act(async () => pending.resolve());

    expect(gallery.files()).toMatchObject({ firstItemIndex: 19, refreshing: false, totalHits: 38 });
    expect(gallery.files().loadMore.isEmpty()).toBe(true);
    expect(gallery.ids()).toEqual([100]);
    await gallery.refresh();
    expect(listingRequests().slice(4)).toEqual([[1, null, "DESC"]]);
  });

  test("a refresh follows the selected linked item to the page it moved to", async () => {
    let refresh = false;
    mockListing((page, params) => {
      if (!refresh) return defaultPage(page, params);
      return params.has("pageContaining")
        ? [200, listingPage(0, [LINKED_ID, 0])]
        : [200, listingPage(page, [page + 100])];
    });
    const gallery = renderListing();
    await gallery.waitForFiles();
    act(() => gallery.result.current.selection.append(gallery.files().list[0]));

    refresh = true;
    await gallery.refresh();
    await waitFor(() => expect(gallery.ids()).toEqual([LINKED_ID, 0]));

    expect(gallery.files()).toMatchObject({ firstItemIndex: 0, refreshing: false });
    expect(
      gallery.result.current.selection
        .asSet()
        .map(({ id }) => id)
        .toArray(),
    ).toEqual([LINKED_ID]);
    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [1, null, "DESC"],
      [0, "77", "DESC"],
    ]);
  });

  test("reloads page zero when refresh removes the entire visible window", async () => {
    let refresh = false;
    mockListing((page, params) =>
      refresh ? [200, listingPage(page, page === 0 ? [100] : [], 1)] : defaultPage(page, params),
    );
    const gallery = renderListing();
    await gallery.waitForFiles();

    refresh = true;
    await gallery.refresh();
    await waitFor(() => expect(gallery.ids()).toEqual([100]));

    expect(gallery.files().firstItemIndex).toBe(0);
    expect(gallery.files().refreshing).toBe(false);
    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [1, null, "DESC"],
      [0, null, "DESC"],
    ]);
  });

  test("an emptied folder refreshes page zero without reloading and can subsequently show new files", async () => {
    let empty = false;
    mockListing((page, params) => (empty ? [200, listingPage(page, [], 0)] : defaultPage(page, params)));
    const gallery = renderListing({ sortOrder: "DESC" });
    await gallery.waitForFiles();

    empty = true;
    await gallery.refresh();
    expect(gallery.settledListing()).toMatchObject({ tag: "empty", refreshing: false });
    expect(listingRequests()).toEqual([
      [0, null, "DESC"],
      [0, null, "DESC"],
    ]);

    empty = false;
    await gallery.refresh();
    expect(gallery.ids()).toEqual([0]);
    expect(listingRequests()).toEqual([
      [0, null, "DESC"],
      [0, null, "DESC"],
      [0, null, "DESC"],
    ]);
  });

  test("retries a prepend superseded by refresh and adds the earlier page exactly once", async () => {
    const firstPrepend = Promise.withResolvers<void>();
    const pendingRefresh = Promise.withResolvers<void>();
    let earlierRequests = 0;
    mockListing(async (page, params) => {
      if (params.has("pageContaining")) return defaultPage(page, params);
      if (page === 1) {
        await pendingRefresh.promise;
        return [200, listingPage(1, [700])];
      }
      earlierRequests += 1;
      if (earlierRequests === 1) {
        await firstPrepend.promise;
        return [200, listingPage(0, [999])];
      }
      return [200, listingPage(0, [0])];
    });
    const gallery = renderListing();
    await gallery.waitForFiles();

    await gallery.loadPrevious();
    await gallery.refresh();
    expect(gallery.files().refreshing).toBe(true);

    await act(async () => firstPrepend.resolve());
    expect(gallery.ids()).toEqual([LINKED_ID]);

    await act(async () => pendingRefresh.resolve());
    expect(gallery.ids()).toEqual([0, 700]);
    expect(gallery.files().firstItemIndex).toBe(0);
    expect(gallery.files().loadPrevious.isEmpty()).toBe(true);
    expect(listingRequests()).toEqual([
      [0, "77", "DESC"],
      [0, null, "DESC"],
      [1, null, "DESC"],
      [0, null, "DESC"],
    ]);
  });

  test("a stale refresh callback reads the bounds after prepend and the order after sort", async () => {
    let refreshing = false;
    mockListing((page, params) => (refreshing ? [200, listingPage(page, [100 + page])] : defaultPage(page, params)));
    const gallery = renderListing();
    await gallery.waitForFiles();
    const staleRefresh = gallery.result.current.refreshListing;

    await gallery.loadPrevious();
    refreshing = true;
    await act(staleRefresh);
    expect(gallery.ids()).toEqual([100, 101]);
    expect(listingRequests().slice(2)).toEqual([
      [0, null, "DESC"],
      [1, null, "DESC"],
    ]);

    gallery.rerender({ ...linkedListing, sortOrder: "ASC" });
    await gallery.waitForFiles();
    await act(staleRefresh);

    expect(gallery.ids()).toEqual([100]);
    expect(listingRequests().slice(4)).toEqual([
      [0, null, "ASC"],
      [0, null, "ASC"],
    ]);
  });

  test("a newer refresh from the same callback supersedes an older refresh", async () => {
    const slow = Promise.withResolvers<void>();
    let refreshes = 0;
    mockListing(async (page, params) => {
      if (params.has("pageContaining")) return defaultPage(page, params);
      refreshes += 1;
      if (refreshes === 1) {
        await slow.promise;
        return [200, listingPage(page, [999], 1)];
      }
      return [200, listingPage(page, [700])];
    });
    const gallery = renderListing();
    await gallery.waitForFiles();
    const refresh = gallery.result.current.refreshListing;

    await act(refresh);
    expect(gallery.files().refreshing).toBe(true);
    await act(refresh);
    expect(gallery.ids()).toEqual([700]);

    await act(async () => slow.resolve());

    expect(gallery.ids()).toEqual([700]);
    expect(gallery.files().refreshing).toBe(false);
    expect(listingRequests()).toHaveLength(3);
  });

  test("a refresh superseded by sorting cannot replace the new pages, selection or bounds", async () => {
    const slow = Promise.withResolvers<void>();
    mockListing(async (page, params) => {
      if (params.get("sortOrder") === "ASC" || params.has("pageContaining")) return defaultPage(page, params);
      await slow.promise;
      return [200, listingPage(page, [999], 2)];
    });
    const gallery = renderListing();
    await gallery.waitForFiles();
    await gallery.refresh();
    expect(gallery.files().refreshing).toBe(true);

    gallery.rerender({ ...linkedListing, sortOrder: "ASC" });
    await gallery.waitForFiles();
    await gallery.loadMore();
    const selected = gallery.files().list[1];
    gallery.result.current.selection.append(selected);
    await act(async () => slow.resolve());

    expect(gallery.ids()).toEqual([0, 1]);
    expect(gallery.files()).toMatchObject({ firstItemIndex: 0, refreshing: false });
    expect(gallery.result.current.selection.includes(selected)).toBe(true);
    await gallery.loadMore();
    expect(gallery.ids()).toEqual([0, 1, 2]);
    expect(listingRequests().slice(-3)).toEqual([
      [0, null, "ASC"],
      [1, null, "ASC"],
      [2, null, "ASC"],
    ]);
  });

  test("a refresh requested in the same commit as a sort leaves the sorted listing pageable", async () => {
    mockListing(defaultPage);
    const gallery = renderListing();
    await gallery.waitForFiles();

    await act(async () => {
      await gallery.result.current.refreshListing();
      gallery.rerender({ ...linkedListing, sortOrder: "ASC" });
    });
    await gallery.waitForFiles();
    await gallery.loadMore();

    expect(gallery.ids()).toEqual([0, 1]);
    expect(gallery.files().refreshing).toBe(false);
  });

  test("a mount effect requesting refresh during the initial load adds no request", async () => {
    const initial = Promise.withResolvers<void>();
    mockListing(async (page, params) => {
      await initial.promise;
      return defaultPage(page, params);
    });
    const listingOf = { tag: "section" as const, section: "Images" as const, path: [] };
    const { result } = renderHook(() => {
      const listing = useGalleryListing({
        listingOf,
        searchTerm: "",
        sortOrder: "DESC",
        orderBy: "name",
        foldersOnly: true,
      });
      // The Move dialog and expanded TreeView nodes call refresh on mount.
      React.useEffect(() => {
        void listing.refreshListing();
      }, []);
      return listing.galleryListing;
    });
    await waitFor(() => expect(listingRequests()).toHaveLength(1));

    await act(async () => initial.resolve());

    expect(result.current).toMatchObject({ tag: "success", value: { tag: "list", refreshing: false } });
    expect(listingRequests()).toEqual([[0, null, "DESC"]]);
  });

  test("a stale local refresh cannot replace the Network Files listing and direct refresh still works", async () => {
    mockListing(defaultPage);
    mockAxios.onGet("gallery/filestores").reply(200, [
      {
        id: 33,
        name: "Filestore",
        fileSystem: { id: 34, name: "Filesystem", clientType: "S3" },
      },
    ]);
    const gallery = renderListing();
    await gallery.waitForFiles();
    const localRefresh = gallery.result.current.refreshListing;

    gallery.rerender({ ...linkedListing, section: "NetworkFiles" });
    await waitFor(() => expect(gallery.ids()).toEqual([33]));
    await act(localRefresh);
    expect(gallery.ids()).toEqual([33]);
    expect(listingRequests()).toEqual([[0, "77", "DESC"]]);

    await gallery.refresh();
    expect(gallery.ids()).toEqual([33]);
    expect(gallery.files().refreshing).toBe(false);
    expect(mockAxios.history.get.filter(({ url }) => url === "gallery/filestores")).toHaveLength(2);
  });
});

function makeFilestore(filesystemType: string, canWrite = true): Filestore {
  return new Filestore({
    id: 42,
    name: "My Filestore",
    filesystemId: 10,
    filesystemName: "My S3 Filesystem",
    filesystemType,
    canWrite,
    ownerName: "gallery:unknownOwner",
  });
}

function makeRemoteFile({ folder, path }: { folder: boolean; path: ReadonlyArray<GalleryFile> }): RemoteFile {
  return new RemoteFile({
    nfsId: null,
    name: "test.jpg",
    folder,
    fileSize: 1024,
    modificationDate: new Date(),
    path,
    logicPath: "42:/test.jpg",
    token: "",
    ownerName: "gallery:unknownOwner",
  });
}

function FilestoreBrowse() {
  const listingOf = React.useMemo(
    () => ({ tag: "section" as const, section: "NetworkFiles" as const, path: [makeFilestore("IRODS")] }),
    [],
  );
  const { galleryListing, refreshListing } = useGalleryListing({
    listingOf,
    searchTerm: "",
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });
  return FetchingData.match<unknown, React.ReactNode>(galleryListing, {
    loading: () => "loading",
    error: () => "error",
    success: () => (
      <button type="button" onClick={() => void refreshListing()}>
        {"Refresh"}
      </button>
    ),
  });
}

describe("browsing a filestore", () => {
  test("a failure shows the reason the server gives", async () => {
    const restoreConsole = silenceConsole(["error"], [/.*/]);
    const reason =
      "This item cannot be opened: version 0.7.0 of the iRODS HTTP API cannot reach a file or folder with a + in its name or path.";
    mockAxios
      .onGet(/gallery\/filestores\/42\/browse/)
      .replyOnce(200, { content: [] })
      .onGet(/gallery\/filestores\/42\/browse/)
      .replyOnce(500, { message: reason });
    const addAlert = vi.fn();
    const user = userEvent.setup();

    render(
      <AlertContext.Provider value={{ addAlert, removeAlert: () => {} }}>
        <FilestoreBrowse />
      </AlertContext.Provider>,
    );
    await user.click(await screen.findByRole("button", { name: "Refresh" }));

    await waitFor(() => {
      expect(addAlert).toHaveBeenCalledWith(expect.objectContaining({ variant: "error", message: reason }));
    });
    restoreConsole();
  });
});

describe("RemoteFile owner fields", () => {
  test("ownerName stays 'Unknown owner' and ownerUsername null", () => {
    const folder = new RemoteFile({
      nfsId: 1,
      name: "common:toolbar.folder",
      folder: true,
      fileSize: 0,
      modificationDate: undefined,
      path: [],
      logicPath: "1:folder",
      token: "token",
      ownerName: "gallery:unknownOwner",
    });

    // Filestore items have no RSpace owner; write provenance is shown separately
    // in the info panel via an on-demand metadata fetch, not on the listing model.
    expect(folder.ownerName).toBe("gallery:unknownOwner");
    expect(folder.ownerUsername).toBeNull();
  });
});

describe("RemoteFile.canMoveToS3", () => {
  test("returns Ok for a non-folder file in an S3 filestore", () => {
    const file = makeRemoteFile({
      folder: false,
      path: [makeFilestore("S3")],
    });
    expect(file.canMoveToS3.isOk).toBe(true);
  });

  test("returns Error for a folder in an S3 filestore", () => {
    const file = makeRemoteFile({
      folder: true,
      path: [makeFilestore("S3")],
    });
    expect(file.canMoveToS3.isOk).toBe(false);
    expect(file.canMoveToS3.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("folder"),
    });
  });

  test("returns Error for a non-folder file in a non-S3 filestore", () => {
    const file = makeRemoteFile({
      folder: false,
      path: [makeFilestore("IRODS")],
    });
    expect(file.canMoveToS3.isOk).toBe(false);
    expect(file.canMoveToS3.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("S3 filestore"),
    });
  });

  test("returns Error when the parent is not a Filestore instance", () => {
    const nonFilestoreParent = makeRemoteFile({
      folder: true,
      path: [],
    });
    const file = makeRemoteFile({
      folder: false,
      path: [nonFilestoreParent],
    });
    expect(file.canMoveToS3.isOk).toBe(false);
  });
});

describe("RemoteFile.canDelete", () => {
  test("returns Ok for a file in a writable S3 filestore", () => {
    const file = makeRemoteFile({ folder: false, path: [makeFilestore("S3")] });
    expect(file.canDelete.isOk).toBe(true);
  });

  test("returns Ok for a folder in a writable S3 filestore", () => {
    const file = makeRemoteFile({ folder: true, path: [makeFilestore("S3")] });
    expect(file.canDelete.isOk).toBe(true);
  });

  test("returns Error for a read-only S3 filestore", () => {
    const file = makeRemoteFile({ folder: false, path: [makeFilestore("S3", false)] });
    expect(file.canDelete.isOk).toBe(false);
    expect(file.canDelete.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("write access"),
    });
  });

  test("returns Error for a non-S3 filestore", () => {
    const file = makeRemoteFile({ folder: false, path: [makeFilestore("IRODS")] });
    expect(file.canDelete.isOk).toBe(false);
    expect(file.canDelete.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("S3 filestore"),
    });
  });
});

describe("RemoteFile.canBeMoved", () => {
  test("returns Ok for an item in a writable S3 filestore", () => {
    const file = makeRemoteFile({ folder: false, path: [makeFilestore("S3")] });
    expect(file.canBeMoved.isOk).toBe(true);
  });

  test("returns Error for a read-only S3 filestore", () => {
    const file = makeRemoteFile({ folder: false, path: [makeFilestore("S3", false)] });
    expect(file.canBeMoved.isOk).toBe(false);
    expect(file.canBeMoved.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("write access"),
    });
  });

  test("returns Error for a non-S3 filestore", () => {
    const file = makeRemoteFile({ folder: false, path: [makeFilestore("IRODS")] });
    expect(file.canBeMoved.isOk).toBe(false);
  });
});

function makeLocalGalleryFile({
  type = "image",
  name = "test.jpg",
}: {
  type?: string;
  name?: string;
} = {}): LocalGalleryFile {
  return new LocalGalleryFile({
    id: dummyId(),
    globalId: "GF_LOCAL",
    name,
    extension: "jpg",
    creationDate: new Date(),
    modificationDate: new Date(),
    description: new Description({ key: "empty" }),
    type,
    isSystemFolder: false,
    isSharedFolder: false,
    ownerId: 1,
    ownerName: "Test User",
    ownerUsername: "testuser",
    path: [],
    gallerySection: "Images",
    size: 1024,
    version: 1,
    thumbnailId: null,
    originalImageId: null,
    metadata: {},
    token: "",
  });
}

describe("LocalGalleryFile.transformFilename", () => {
  test("preserves the extension of a regular file", () => {
    const file = makeLocalGalleryFile();
    expect(file.transformFilename(() => "renamed")).toBe("renamed.jpg");
  });

  test("does not treat part of a snippet name as an extension", () => {
    const file = makeLocalGalleryFile({ type: "Snippet", name: "Protocol v1.2" });
    expect(file.transformFilename(() => "renamed")).toBe("renamed");
  });

  test("does not append the name of a file without an extension", () => {
    const file = makeLocalGalleryFile({ name: "README" });
    expect(file.transformFilename(() => "renamed")).toBe("renamed");
  });

  test("does not append the name of a file ending in a dot", () => {
    const file = makeLocalGalleryFile({ name: "notes." });
    expect(file.transformFilename(() => "renamed")).toBe("renamed");
  });
});

describe("LocalGalleryFile.canMoveToIrods", () => {
  test("returns Ok for a non-folder file", () => {
    const file = makeLocalGalleryFile();
    expect(file.canMoveToIrods.isOk).toBe(true);
  });

  test("returns Error for a folder", () => {
    const file = makeLocalGalleryFile({ type: "Folder" });
    expect(file.canMoveToIrods.isOk).toBe(false);
    expect(file.canMoveToIrods.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("folder"),
    });
  });
});

describe("LocalGalleryFile.canViewVersionHistory", () => {
  test("returns Ok for a non-folder file", () => {
    const file = makeLocalGalleryFile();
    expect(file.canViewVersionHistory.isOk).toBe(true);
  });

  /*
   * A snippet is a Record, not an EcatMediaFile, so nothing ever gives it a new
   * version and the endpoint cannot audit it. Without this the menu item would
   * be enabled on an item whose history can only ever fail to load.
   */
  test("returns Error for a snippet", () => {
    const file = makeLocalGalleryFile({ type: "Snippet" });
    expect(file.canViewVersionHistory.isOk).toBe(false);
    expect(file.canViewVersionHistory.orElseGet(([e]) => e)).toMatchObject({
      message: "Snippets do not have a version history.",
    });
  });
});

describe("LocalGalleryFile.canMoveToS3", () => {
  test("returns Ok for a non-folder file", () => {
    const file = makeLocalGalleryFile();
    expect(file.canMoveToS3.isOk).toBe(true);
  });

  test("returns Error for a folder", () => {
    const file = makeLocalGalleryFile({ type: "Folder" });
    expect(file.canMoveToS3.isOk).toBe(false);
    expect(file.canMoveToS3.orElseGet(([e]) => e)).toMatchObject({
      message: expect.stringContaining("folder"),
    });
  });
});
