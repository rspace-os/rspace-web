import { afterEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import React from "react";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import axios from "@/common/axios";
import AlertContext from "@/stores/contexts/Alert";
import * as FetchingData from "../../../util/fetchingData";
import {
  canDropFilesInto,
  Description,
  directUploadDestination,
  dummyId,
  Filestore,
  type GalleryFile,
  LocalGalleryFile,
  RemoteFile,
  useGalleryListing,
} from "../useGalleryListing";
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

function RefreshableFilestores() {
  const listingOf = React.useMemo(() => ({ tag: "section" as const, section: "NetworkFiles" as const, path: [] }), []);
  const { galleryListing, refreshListing } = useGalleryListing({
    listingOf,
    searchTerm: "",
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });
  return FetchingData.match(galleryListing, {
    loading: () => <>{"loading"}</>,
    error: () => <>{"error"}</>,
    success: (listing) => (
      <button type="button" onClick={() => void refreshListing()}>
        {listing.refreshing ? "refreshing" : listing.tag}
      </button>
    ),
  });
}

describe("refreshing the Filestores section", () => {
  test("keeps the listing shown, so the tree view keeps its expanded folders", async () => {
    const user = userEvent.setup();
    let respond = () => {};
    mockAxios
      .onGet(/gallery\/filestores$/)
      .replyOnce(200, [{ id: 1, name: "a", fileSystem: { id: 10, name: "s3", clientType: "S3" } }])
      .onGet(/gallery\/filestores$/)
      .replyOnce(
        () =>
          new Promise((resolve) => {
            respond = () => resolve([200, []]);
          }),
      );
    render(<RefreshableFilestores />);

    await user.click(await screen.findByRole("button", { name: "list" }));

    expect(await screen.findByRole("button", { name: "refreshing" })).toBeInTheDocument();
    respond();
    expect(await screen.findByRole("button", { name: "empty" })).toBeInTheDocument();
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

describe("direct upload into a filestore", () => {
  function s3Filestore({ directUploadEnabled, canWrite = true }: { directUploadEnabled: boolean; canWrite?: boolean }) {
    return new Filestore({
      id: 42,
      name: "My Filestore",
      filesystemId: 10,
      filesystemName: "My S3 Filesystem",
      filesystemType: "S3",
      canWrite,
      directUploadEnabled,
      ownerName: "gallery:unknownOwner",
    });
  }

  test("the filestore itself is its root folder", () => {
    expect(directUploadDestination(s3Filestore({ directUploadEnabled: true, canWrite: false }))).toEqual({
      filestoreId: 42,
      canWrite: false,
      folderPath: "",
    });
  });

  test("a folder inside it uploads to that folder's path", () => {
    const folder = makeRemoteFile({ folder: true, path: [s3Filestore({ directUploadEnabled: true })] });
    expect(directUploadDestination(folder)).toEqual({ filestoreId: 42, canWrite: true, folderPath: "/test.jpg" });
  });

  test.each([
    ["the setting is off", s3Filestore({ directUploadEnabled: false })],
    ["a folder of a filestore with the setting off", makeRemoteFile({ folder: true, path: [makeFilestore("S3")] })],
    ["there is no folder", undefined],
  ])("there is no destination when %s", (_label, folder) => {
    expect(directUploadDestination(folder)).toBeNull();
  });

  test.each([
    ["a filestore with direct upload and write access", s3Filestore({ directUploadEnabled: true }), true],
    [
      "a filestore with direct upload but no write access",
      s3Filestore({ directUploadEnabled: true, canWrite: false }),
      false,
    ],
    [
      "a folder of a filestore without direct upload",
      makeRemoteFile({ folder: true, path: [makeFilestore("S3")] }),
      false,
    ],
    ["a Gallery folder", makeLocalGalleryFile({ type: "Folder" }), true],
    [
      "a file of a filestore with direct upload",
      makeRemoteFile({ folder: false, path: [s3Filestore({ directUploadEnabled: true })] }),
      false,
    ],
  ])("files can be dropped into %s: %s", (_label, folder, expected) => {
    expect(canDropFilesInto(folder)).toBe(expected);
  });

  function FilestoreFlags() {
    const listingOf = React.useMemo(
      () => ({ tag: "section" as const, section: "NetworkFiles" as const, path: [] }),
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
      success: (listing) =>
        listing.tag === "list"
          ? listing.list
              .map((f) => `${f.name}=${f instanceof Filestore && f.directUploadEnabled}`)
              .sort()
              .join(",")
          : listing.reason,
    });
  }

  test("only the file system's directUploadEnabled true enables it", async () => {
    const filestore = (id: number, name: string, directUploadEnabled?: unknown) => ({
      id,
      name,
      fileSystem: {
        id: 10,
        name: "s3",
        clientType: "S3",
        ...(directUploadEnabled === undefined ? {} : { directUploadEnabled }),
      },
    });
    mockAxios
      .onGet(/gallery\/filestores$/)
      .reply(200, [filestore(1, "a", true), filestore(2, "b", false), filestore(3, "c", "true"), filestore(4, "d")]);

    render(<FilestoreFlags />);

    expect(await screen.findByText("a=true,b=false,c=false,d=false")).toBeInTheDocument();
  });
});
