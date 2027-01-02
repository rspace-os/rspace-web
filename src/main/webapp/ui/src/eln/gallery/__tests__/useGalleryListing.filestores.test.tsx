import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import React from "react";
import { server } from "@/__tests__/mswServer";
import * as FetchingData from "../../../util/fetchingData";
import { Filestore, useGalleryListing } from "../useGalleryListing";

function useFilestoresSection() {
  const listingOf = React.useMemo(() => ({ tag: "section" as const, section: "NetworkFiles" as const, path: [] }), []);
  return useGalleryListing({ listingOf, searchTerm: "", sortOrder: "DESC", orderBy: "modificationDate" });
}

function RefreshableFilestores() {
  const { galleryListing, refreshListing } = useFilestoresSection();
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

function FilestoreFlags() {
  const { galleryListing } = useFilestoresSection();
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

describe("refreshing the Filestores section", () => {
  test("keeps the listing shown, so the tree view keeps its expanded folders", async () => {
    const user = userEvent.setup();
    let respond = () => {};
    const secondResponse = new Promise<void>((resolve) => {
      respond = resolve;
    });
    let calls = 0;
    server.use(
      http.get("*/api/v1/gallery/filestores", async () => {
        calls++;
        if (calls === 1) return HttpResponse.json([filestore(1, "a")]);
        await secondResponse;
        return HttpResponse.json([]);
      }),
    );
    render(<RefreshableFilestores />);

    await user.click(await screen.findByRole("button", { name: "list" }));

    expect(await screen.findByRole("button", { name: "refreshing" })).toBeInTheDocument();
    respond();
    expect(await screen.findByRole("button", { name: "empty" })).toBeInTheDocument();
  });
});

describe("direct upload into a filestore", () => {
  test("only the file system's directUploadEnabled true enables it", async () => {
    server.use(
      http.get("*/api/v1/gallery/filestores", () =>
        HttpResponse.json([
          filestore(1, "a", true),
          filestore(2, "b", false),
          filestore(3, "c", "true"),
          filestore(4, "d"),
        ]),
      ),
    );

    render(<FilestoreFlags />);

    expect(await screen.findByText("a=true,b=false,c=false,d=false")).toBeInTheDocument();
  });
});
