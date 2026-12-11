import "@/__tests__/__mocks__/matchMedia";
import { render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";

vi.mock("@/eln/gallery/components/Sidebar", () => ({ default: () => null }));
vi.mock("@/eln/gallery/components/MainPanel", () => ({ default: () => null }));
vi.mock("@/components/AppBar", () => ({ default: () => null }));
const { useGalleryListing } = vi.hoisted(() => ({
  useGalleryListing: vi.fn((_args: { orderBy: string; sortOrder: string }) => ({
    galleryListing: { tag: "loading" },
    folderId: { tag: "loading" },
    refreshListing: () => Promise.resolve(),
  })),
}));
vi.mock("@/eln/gallery/useGalleryListing", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/eln/gallery/useGalleryListing")>()),
  useGalleryListing,
}));

import GalleryPicker from "..";

describe("Gallery picker preferences", () => {
  it("lists files in the sort order the user last chose", async () => {
    server.use(
      http.get("/userform/ajax/preference", () =>
        HttpResponse.json({ GALLERY_SORT_BY: { value: "name" }, GALLERY_SORT_ORDER: { value: "ASC" } }),
      ),
    );

    render(<GalleryPicker open onClose={() => {}} onSubmit={() => {}} />);

    await vi.waitFor(() => {
      expect(useGalleryListing).toHaveBeenLastCalledWith(
        expect.objectContaining({ orderBy: "name", sortOrder: "ASC" }),
      );
    });
  });
});
