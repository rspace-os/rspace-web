import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent, { PointerEventsCheckLevel } from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import type React from "react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";
import { LandmarksProvider } from "@/components/LandmarksContext";
import Result from "@/util/result";

vi.mock("@/eln/gallery/components/Sidebar", () => ({ default: () => null }));
vi.mock("@/components/AppBar", () => ({ default: () => null }));
// the Actions menu mounts the export dialog, which this test does not open
vi.mock("@/Export/ExportDialog", () => ({ default: () => null }));
// the picker opens in tree view, and switching view is kept for the rest of the test
vi.mock("@/hooks/api/useUiPreference", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/hooks/api/useUiPreference")>();
  const { useState } = await import("react");
  return {
    ...actual,
    default: (key: unknown, { defaultValue }: { defaultValue: unknown }) =>
      useState(key === actual.PREFERENCES.GALLERY_VIEW_MODE ? "tree" : defaultValue),
  };
});
// PhotoSwipe does not run under jsdom; show the URL the lightbox was opened with.
vi.mock("@/components/ImagePreview", () => ({
  default: ({ link }: { link: string }) => (
    <div role="dialog" aria-label="Image preview">
      <img alt="Full size preview" src={link} />
    </div>
  ),
}));

import GalleryPicker from "..";

const PICKER = { name: "common:appBar.sections.gallery.title" };

const galleryFile = (id: number, name: string, type: string, extension: string | null) => ({
  id,
  oid: { idString: `GL${id}` },
  name,
  type,
  extension,
  creationDate: 1729609058000,
  modificationDate: 1729609058000,
  description: null,
  thumbnailId: null,
  size: 5,
  version: 1,
});

const listingOf = (results: Array<ReturnType<typeof galleryFile>>) =>
  HttpResponse.json({ data: { items: { totalHits: results.length, totalPages: 1, results } } });

/*
 * The top level holds an image and a folder, and the folder holds another
 * image. Records which files are downloaded.
 */
function stubEndpoints() {
  const downloads: Array<string> = [];
  server.use(
    ...appShellHandlers(),
    http.get("/deploymentproperties/ajax/property", () => HttpResponse.json(false)),
    http.get("/collaboraOnline/supportedExts", () => HttpResponse.json({})),
    http.get("/officeOnline/supportedExts", () => HttpResponse.json({})),
    http.get("/gallery/getUploadedFiles", ({ request }) =>
      new URL(request.url).searchParams.get("currentFolderId") === "2"
        ? listingOf([galleryFile(3, "nested.jpg", "Image", "jpg")])
        : listingOf([galleryFile(1, "top.jpg", "Image", "jpg"), galleryFile(2, "Folder", "Folder", null)]),
    ),
    // the info panel of the selected file
    http.get("/gallery/ajax/getLinkedDocuments/:id", () => HttpResponse.json({ data: [], error: null, success: true })),
    http.get("/workspace/getReferencingInventoryItems/:globalId", () => HttpResponse.json({ referencingItems: [] })),
    http.get("/workspace/getAttachingInventoryItems/:globalId", () => HttpResponse.json({ referencingItems: [] })),
    http.get("/userform/ajax/inventoryOauthToken", () => HttpResponse.json({ data: "token" })),
    http.get("/api/v1/files/:id/file", ({ params }) => {
      downloads.push(String(params.id));
      return new HttpResponse(new Blob(["content"]));
    }),
  );
  return { downloads };
}

function renderPicker() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const picker = (open: boolean) => (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter>
        <LandmarksProvider>
          <GalleryPicker open={open} onClose={() => {}} onSubmit={() => {}} validateSelection={() => Result.Ok(null)} />
        </LandmarksProvider>
      </MemoryRouter>
    </QueryClientProvider>
  );
  const { rerender } = render(picker(true));
  return { setOpen: (open: boolean) => rerender(picker(open)) as React.ReactNode };
}

function trackObjectUrls() {
  const created: Array<string> = [];
  const createObjectURL = URL.createObjectURL.bind(URL);
  vi.spyOn(URL, "createObjectURL").mockImplementation((blob) => {
    const url = createObjectURL(blob);
    created.push(url);
    return url;
  });
  const revokeObjectURL = vi.spyOn(URL, "revokeObjectURL");
  return { created, revokeObjectURL };
}

beforeEach(() => {
  // the tree view scrolls the focused item into view, which jsdom does not implement
  Object.defineProperty(HTMLElement.prototype, "scrollIntoView", { configurable: true, value: () => {} });
});

afterEach(() => {
  vi.restoreAllMocks();
  Reflect.deleteProperty(HTMLElement.prototype, "scrollIntoView");
});

describe("Gallery picker", () => {
  test("a file selected in a tree view folder and viewed from carousel view leaves no URL after close", async () => {
    const { created, revokeObjectURL } = trackObjectUrls();
    const { downloads } = stubEndpoints();
    const user = userEvent.setup({ pointerEventsCheck: PointerEventsCheckLevel.Never });
    const { setOpen } = renderPicker();

    (await screen.findByRole("treeitem", { name: /^Folder/ })).focus();
    await user.keyboard("{ArrowRight}");
    const nestedFile = await screen.findByRole("treeitem", { name: "nested.jpg" });
    // the label ignores pointer events and the click reaches the tree item's content; keys would start a drag
    await user.click(within(nestedFile).getByText("nested.jpg"));
    await waitFor(() => {
      expect(nestedFile).toHaveAttribute("aria-selected", "true");
    });

    await user.click(screen.getByRole("button", { name: "gallery:mainPanel.views" }));
    await user.click(screen.getByRole("menuitem", { name: /gallery:mainPanel\.carouselView/ }));
    await waitFor(() => {
      expect(screen.getByRole("img", { name: "gallery:carousel.previewAlt" })).toHaveAttribute(
        "src",
        expect.stringMatching(/^blob:/),
      );
    });

    await user.click(screen.getByRole("button", { name: "gallery:actionsMenu.actions" }));
    await user.click(
      within(screen.getByRole("menu", { name: "gallery:actionsMenu.label" })).getByRole("menuitem", {
        name: /gallery:actionsMenu\.view/,
      }),
    );
    await waitFor(() => {
      expect(screen.getByRole("img", { name: "Full size preview", hidden: true })).toHaveAttribute(
        "src",
        expect.stringMatching(/^blob:/),
      );
    });
    setOpen(false);
    await waitFor(() => {
      expect(screen.queryByRole("dialog", PICKER)).not.toBeInTheDocument();
    });

    expect(created.length).toBeGreaterThan(0);
    for (const url of created) expect(revokeObjectURL).toHaveBeenCalledWith(url);
    // carousel view deselected the folder's file, so viewing showed the file it displays
    expect(downloads).toEqual(["1"]);
  });
});
