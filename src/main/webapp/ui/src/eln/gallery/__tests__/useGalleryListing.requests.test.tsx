import { beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { act, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { delay, HttpResponse, http } from "msw";
import React from "react";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import AlertContext from "../../../stores/contexts/Alert";
import * as FetchingData from "../../../util/fetchingData";
import { Filestore, type GalleryFile, useGalleryListing } from "../useGalleryListing";

const { login } = vi.hoisted(() => ({
  login: vi.fn<(filesystem: { filesystemName: string; filesystemId: number }) => Promise<boolean>>(),
}));
vi.mock("../components/FilestoreLoginDialog", () => ({ useFilestoreLogin: () => ({ login }) }));

const LISTING = "/gallery/getUploadedFiles";

// Ids derive from the name, so the same file keeps its id and files on different pages never share one.
const idOf = (name: string): number => [...name].reduce((hash, c) => (hash * 31 + c.charCodeAt(0)) % 1_000_000, 7);

function listingPage(names: ReadonlyArray<string>, totalPages = 1) {
  return {
    data: {
      parentId: 1,
      items: {
        totalHits: names.length * totalPages,
        totalPages,
        results: names.map((name) => ({
          id: idOf(name),
          oid: { idString: `GL${idOf(name)}` },
          name,
          ownerId: 1,
          ownerFullName: "user user",
          ownerUsername: "user1a",
          description: null,
          creationDate: 1729609058000,
          modificationDate: 1729609057680,
          type: "Image",
          extension: "png",
          thumbnailId: null,
          size: 1,
          version: 1,
          originalImageOid: null,
        })),
      },
    },
  };
}

const NO_PATH: ReadonlyArray<GalleryFile> = [];

function Listing({
  searchTerm,
  section = "Images",
  path = NO_PATH,
}: {
  searchTerm: string;
  section?: "Images" | "Documents" | "NetworkFiles";
  path?: ReadonlyArray<GalleryFile>;
}) {
  const listingOf = React.useMemo(() => ({ tag: "section" as const, section, path }), [section, path]);
  const { galleryListing, refreshListing } = useGalleryListing({
    listingOf,
    searchTerm,
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });
  return FetchingData.match(galleryListing, {
    loading: () => "loading",
    error: () => "error",
    success: (listing) => {
      if (listing.tag === "empty") return listing.reason;
      return (
        <>
          <ul>
            {listing.list.map((file) => (
              <li key={file.key}>{file.name}</li>
            ))}
          </ul>
          {listing.loadMore
            .map((loadMore) => (
              <button key="loadMore" type="button" onClick={() => void loadMore()}>
                {"Load more"}
              </button>
            ))
            .orElse(null)}
          <button type="button" onClick={() => void refreshListing()}>
            {"Refresh"}
          </button>
        </>
      );
    },
  });
}

describe("useGalleryListing requests", () => {
  test("A slower response for an earlier search does not replace the current listing", async () => {
    let releaseOldSearch = (): void => {};
    const oldSearchReleased = new Promise<void>((resolve) => {
      releaseOldSearch = resolve;
    });
    server.use(
      http.get(LISTING, async ({ request }) => {
        if (new URL(request.url).searchParams.get("name") === "first") {
          await oldSearchReleased;
          return HttpResponse.json(listingPage(["first.png"]));
        }
        return HttpResponse.json(listingPage(["second.png"]));
      }),
    );

    const { rerender } = render(<Listing searchTerm="first" />);
    rerender(<Listing searchTerm="second" />);
    expect(await screen.findByText("second.png")).toBeInTheDocument();

    releaseOldSearch();
    await delay(50);

    expect(screen.getByText("second.png")).toBeInTheDocument();
    expect(screen.queryByText("first.png")).not.toBeInTheDocument();
  });

  test("Load More can be retried after the next page fails, and the failure is reported", async () => {
    let nextPageFails = true;
    server.use(
      http.get(LISTING, ({ request }) => {
        if (new URL(request.url).searchParams.get("pageNumber") === "0") {
          return HttpResponse.json(listingPage(["page0.png"], 2));
        }
        if (nextPageFails) return new HttpResponse(null, { status: 503 });
        return HttpResponse.json(listingPage(["page1.png"], 2));
      }),
    );
    const addAlert = vi.fn();
    onTestFinished(silenceConsole(["error"], ["status code 503"]));
    const user = userEvent.setup();

    render(
      <AlertContext.Provider value={{ addAlert, removeAlert: () => {} }}>
        <Listing searchTerm="" />
      </AlertContext.Provider>,
    );
    await user.click(await screen.findByRole("button", { name: "Load more" }));

    await vi.waitFor(() => {
      expect(addAlert).toHaveBeenCalledWith(
        expect.objectContaining({ variant: "error", title: "gallery:listing.alerts.retrieveGalleryFilesFailed" }),
      );
    });
    nextPageFails = false;
    await user.click(screen.getByRole("button", { name: "Load more" }));

    expect(await screen.findByText("page1.png")).toBeInTheDocument();
    expect(screen.getByText("page0.png")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Load more" })).not.toBeInTheDocument();
  });

  test("A refresh that finishes after navigating away does not replace the new listing", async () => {
    let holdRefresh = false;
    let releaseRefresh = (): void => {};
    const refreshReleased = new Promise<void>((resolve) => {
      releaseRefresh = resolve;
    });
    server.use(
      http.get(LISTING, async ({ request }) => {
        if (new URL(request.url).searchParams.get("mediatype") === "Documents") {
          return HttpResponse.json(listingPage(["document.pdf"]));
        }
        if (holdRefresh) {
          await refreshReleased;
          return HttpResponse.json(listingPage(["refreshed-image.png"]));
        }
        return HttpResponse.json(listingPage(["image.png"]));
      }),
    );
    const user = userEvent.setup();

    const { rerender } = render(<Listing searchTerm="" section="Images" />);
    await screen.findByText("image.png");
    holdRefresh = true;
    await user.click(screen.getByRole("button", { name: "Refresh" }));
    rerender(<Listing searchTerm="" section="Documents" />);
    expect(await screen.findByText("document.pdf")).toBeInTheDocument();

    releaseRefresh();
    await delay(50);

    expect(screen.getByText("document.pdf")).toBeInTheDocument();
    expect(screen.queryByText("refreshed-image.png")).not.toBeInTheDocument();
  });

  test("Two Load More clicks in the same tick request the next page once", async () => {
    const nextPageRequests: Array<string> = [];
    server.use(
      http.get(LISTING, async ({ request }) => {
        const pageNumber = new URL(request.url).searchParams.get("pageNumber") ?? "0";
        if (pageNumber === "0") return HttpResponse.json(listingPage(["page0.png"], 2));
        nextPageRequests.push(pageNumber);
        return HttpResponse.json(listingPage(["page1.png"], 2));
      }),
    );
    render(<Listing searchTerm="" />);
    const loadMore = await screen.findByRole("button", { name: "Load more" });

    act(() => {
      fireEvent.click(loadMore);
      fireEvent.click(loadMore);
    });

    expect(await screen.findByText("page1.png")).toBeInTheDocument();
    expect(nextPageRequests).toEqual(["1"]);
  });

  describe("A Network Files login that settles after navigating away leaves the new listing alone", () => {
    const FILESTORE_PATH: ReadonlyArray<GalleryFile> = [
      new Filestore({
        id: 42,
        name: "My Filestore",
        filesystemId: 10,
        filesystemName: "My Filesystem",
        filesystemType: "SAMBA",
        canWrite: true,
        ownerName: "gallery:unknownOwner",
      }),
    ];
    beforeEach(() => {
      login.mockReset();
    });

    function setUpLoginRequiredThenNavigate(): { browseRequests: () => number; settleLogin: (ok: boolean) => void } {
      let browseRequests = 0;
      server.use(
        http.get("/api/v1/gallery/filestores/42/browse", () => {
          browseRequests++;
          return HttpResponse.json({ message: "Call '/login' endpoint first." }, { status: 403 });
        }),
        http.get(LISTING, ({ request }) =>
          HttpResponse.json(
            listingPage(new URL(request.url).searchParams.get("mediatype") === "Images" ? ["image.png"] : []),
          ),
        ),
      );
      // The superseded browse request logs its 403 before the login dialog opens.
      onTestFinished(silenceConsole(["error"], ["status code 403"]));
      let settleLogin = (_ok: boolean): void => {};
      login.mockImplementation(
        () =>
          new Promise<boolean>((resolve) => {
            settleLogin = resolve;
          }),
      );
      return { browseRequests: () => browseRequests, settleLogin: (ok) => settleLogin(ok) };
    }

    test("Cancelling the login does not put the new listing into an error state", async () => {
      const { settleLogin } = setUpLoginRequiredThenNavigate();
      const { rerender } = render(<Listing searchTerm="" section="NetworkFiles" path={FILESTORE_PATH} />);
      await vi.waitFor(() => expect(login).toHaveBeenCalled());
      rerender(<Listing searchTerm="" section="Documents" />);
      const emptyReason = await screen.findByText(/^gallery:listing\.empty\./);
      const reasonBeforeLogin = emptyReason.textContent;

      settleLogin(false);
      await delay(50);

      expect(screen.getByText(/^gallery:listing\.empty\./)).toHaveTextContent(reasonBeforeLogin ?? "");
      expect(screen.queryByText("gallery:listing.empty.errorLoadingFiles")).not.toBeInTheDocument();
    });

    test("Logging in does not retry the old request or clear the new listing", async () => {
      const { settleLogin, browseRequests } = setUpLoginRequiredThenNavigate();
      const { rerender } = render(<Listing searchTerm="" section="NetworkFiles" path={FILESTORE_PATH} />);
      await vi.waitFor(() => expect(login).toHaveBeenCalled());
      rerender(<Listing searchTerm="" section="Images" />);
      expect(await screen.findByText("image.png")).toBeInTheDocument();

      settleLogin(true);
      await delay(50);

      expect(screen.getByText("image.png")).toBeInTheDocument();
      expect(browseRequests()).toBe(1);
    });
  });
});
