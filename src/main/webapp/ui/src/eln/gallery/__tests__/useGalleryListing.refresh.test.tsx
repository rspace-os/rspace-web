import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import React from "react";
import { server } from "@/__tests__/mswServer";
import * as FetchingData from "../../../util/fetchingData";
import type { GallerySection } from "../common";
import { useGalleryListing } from "../useGalleryListing";
import imagesPage from "./getUploadedFiles_1.json";
import dmpsPage from "./getUploadedFiles_2.json";

function SectionSwitcher() {
  const [section, setSection] = React.useState<GallerySection>("DMPs");
  // useGalleryListing reloads whenever listingOf changes identity.
  const listingOf = React.useMemo(() => ({ tag: "section" as const, section, path: [] }), [section]);
  const { galleryListing, refreshListing } = useGalleryListing({
    listingOf,
    searchTerm: "",
    sortOrder: "DESC",
    orderBy: "modificationDate",
  });
  return (
    <div>
      <button type="button" onClick={() => void refreshListing()}>
        {"Refresh"}
      </button>
      <button type="button" onClick={() => setSection("Images")}>
        {"Images"}
      </button>
      {FetchingData.match(galleryListing, {
        loading: () => "loading",
        error: () => "error",
        success: (listing) =>
          listing.tag === "list"
            ? `${listing.list.length} results${listing.refreshing ? ", refreshing" : ""}`
            : listing.reason,
      })}
    </div>
  );
}

describe("useGalleryListing refresh", () => {
  test("drops a refresh response that arrives after the user has switched section", async () => {
    const user = userEvent.setup();
    let dmpRequests = 0;
    let releaseDmpRefresh = () => {};
    const dmpRefreshHeld = new Promise<void>((resolve) => {
      releaseDmpRefresh = resolve;
    });
    server.use(
      http.get("/gallery/getUploadedFiles", async ({ request }) => {
        const mediatype = new URL(request.url).searchParams.get("mediatype");
        if (mediatype === "Images") return HttpResponse.json(imagesPage);
        dmpRequests++;
        if (dmpRequests > 1) await dmpRefreshHeld;
        return HttpResponse.json(dmpsPage);
      }),
    );

    render(<SectionSwitcher />);
    expect(await screen.findByText("15 results")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Refresh" }));
    await waitFor(() => expect(dmpRequests).toBe(2));
    await user.click(screen.getByRole("button", { name: "Images" }));
    expect(await screen.findByText("19 results, refreshing")).toBeInTheDocument();

    releaseDmpRefresh();
    expect(await screen.findByText("19 results")).toBeInTheDocument();
  });
});
