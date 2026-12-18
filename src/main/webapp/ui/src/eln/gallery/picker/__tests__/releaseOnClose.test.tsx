import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import type React from "react";
import { afterEach, describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { LandmarksProvider } from "@/components/LandmarksContext";
import * as FetchingData from "@/util/fetchingData";
import Result from "@/util/result";

vi.mock("@/eln/gallery/components/Sidebar", () => ({ default: () => null }));
vi.mock("@/components/AppBar", () => ({ default: () => null }));
vi.mock("@/hooks/api/useUiPreference", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useUiPreference")>()),
  default: (_key: string, { defaultValue }: { defaultValue: unknown }) => [defaultValue, () => {}],
}));
// The picker's main panel shown in its carousel view, driven by the picker's own listing.
vi.mock("@/eln/gallery/components/MainPanel", async () => {
  const { default: Carousel } = await import("@/eln/gallery/components/Carousel");
  return {
    default: ({ galleryListing }: { galleryListing: FetchingData.Fetched<{ tag: string }> }) =>
      FetchingData.getSuccessValue(galleryListing)
        .map((listing) => (listing.tag === "list" ? <Carousel listing={listing as never} /> : null))
        .orElse(null),
  };
});
/*
 * PhotoSwipe does not run under jsdom; show the URL the lightbox was opened
 * with. Previews render beside the picker's dialog, which hides its siblings
 * from the accessibility tree while it is open, so they are queried with
 * `hidden`.
 */
vi.mock("@/components/ImagePreview", () => ({
  default: ({ link }: { link: string }) => (
    <div role="dialog" aria-label="Image preview">
      <img alt="Full size preview" src={link} />
    </div>
  ),
}));
// pdf.js cannot load documents under jsdom; expose the loaded URL instead.
vi.mock("react-pdf", () => ({
  pdfjs: { GlobalWorkerOptions: {} },
  Document: ({ file }: { file: string }) => <div role="document" aria-label={file} />,
  Page: () => null,
}));

import GalleryPicker from "..";

const PICKER = { name: "common:appBar.sections.gallery.title" };

const KINDS = {
  image: {
    file: { name: "photo.jpg", type: "Image", extension: "jpg" },
    loading: "gallery:carousel.loadingImage",
    loadedPreview: (_url: string) => screen.getByRole("button", { name: "gallery:carousel.previewAlt" }),
    carouselUrl: () => screen.getByRole("img", { name: "gallery:carousel.previewAlt" }).getAttribute("src"),
    previewUrl: () =>
      screen.queryByRole("dialog", { name: "Image preview", hidden: true }) &&
      screen.getByRole("img", { name: "Full size preview", hidden: true }).getAttribute("src"),
  },
  pdf: {
    file: { name: "paper.pdf", type: "Document", extension: "pdf" },
    loading: "gallery:carousel.loadingPdf",
    loadedPreview: (url: string) => screen.getByRole("button", { name: url }),
    carouselUrl: () => screen.getAllByRole("document")[0]?.getAttribute("aria-label") ?? null,
    // the PDF preview's document is the one outside the picker
    previewUrl: () =>
      screen
        .queryAllByRole("document", { hidden: true })
        .find((d) => !screen.getByRole("dialog", { ...PICKER, hidden: true }).contains(d))
        ?.getAttribute("aria-label"),
  },
};
type Kind = keyof typeof KINDS;

/*
 * Serves a listing of one file and its content, recording each download. A
 * download is not answered until `downloadsHeldUntil` resolves.
 */
function stubEndpoints(kind: Kind, downloadsHeldUntil: Promise<void> = Promise.resolve()) {
  const downloads: Array<string> = [];
  server.use(
    http.get("/deploymentproperties/ajax/property", () => HttpResponse.json(false)),
    http.get("/collaboraOnline/supportedExts", () => HttpResponse.json({})),
    http.get("/officeOnline/supportedExts", () => HttpResponse.json({})),
    http.get("/gallery/getUploadedFiles", () =>
      HttpResponse.json({
        data: {
          items: {
            totalHits: 1,
            totalPages: 1,
            results: [
              {
                id: 1,
                oid: { idString: "GL1" },
                ...KINDS[kind].file,
                creationDate: 1729609058000,
                modificationDate: 1729609058000,
                description: null,
                thumbnailId: null,
                size: 5,
                version: 1,
              },
            ],
          },
        },
      }),
    ),
    http.get("/api/v1/files/:id/file", async ({ params }) => {
      downloads.push(String(params.id));
      await downloadsHeldUntil;
      return new HttpResponse(new Blob(["content"]));
    }),
  );
  return { downloads };
}

function renderPicker() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const picker = (open: boolean) => (
    <QueryClientProvider client={queryClient}>
      <LandmarksProvider>
        <GalleryPicker open={open} onClose={() => {}} onSubmit={() => {}} validateSelection={() => Result.Ok(null)} />
      </LandmarksProvider>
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

async function closeAndReopen(setOpen: (open: boolean) => void) {
  setOpen(false);
  // the content unmounts, and the downloads are released, once the exit transition ends
  await waitFor(() => {
    expect(screen.queryByRole("dialog", PICKER)).not.toBeInTheDocument();
  });
  setOpen(true);
  await screen.findByRole("dialog", PICKER);
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("Gallery picker", () => {
  test.each(Object.keys(KINDS) as Array<Kind>)(
    "closing releases the carousel's %s URL, and reopening downloads the file again",
    async (kind) => {
      const { created, revokeObjectURL } = trackObjectUrls();
      const { downloads } = stubEndpoints(kind);
      const { setOpen } = renderPicker();
      await waitFor(() => {
        expect(KINDS[kind].carouselUrl()).toMatch(/^blob:/);
      });
      const firstUrl = KINDS[kind].carouselUrl();

      await closeAndReopen(setOpen);

      expect(revokeObjectURL).toHaveBeenCalledWith(firstUrl);
      await waitFor(() => {
        expect(KINDS[kind].carouselUrl()).toMatch(/^blob:/);
      });
      expect(KINDS[kind].carouselUrl()).not.toBe(firstUrl);
      expect(downloads).toEqual(["1", "1"]);
      expect(created).toHaveLength(2);
    },
  );

  test.each(Object.keys(KINDS) as Array<Kind>)(
    "a %s preview still loading when the picker closes does not open after it reopens",
    async (kind) => {
      const { created, revokeObjectURL } = trackObjectUrls();
      let releaseDownloads = () => {};
      const { downloads } = stubEndpoints(
        kind,
        new Promise((resolve) => {
          releaseDownloads = resolve;
        }),
      );
      const user = userEvent.setup();
      const { setOpen } = renderPicker();
      const loadingPreview = await screen.findByRole("button", { name: KINDS[kind].loading });
      loadingPreview.focus();
      await user.keyboard("{Enter}");

      await closeAndReopen(setOpen);
      await waitFor(() => {
        expect(downloads).toEqual(["1", "1"]);
      });
      releaseDownloads();

      await waitFor(() => {
        expect(KINDS[kind].carouselUrl()).toMatch(/^blob:/);
      });
      expect(created).toHaveLength(2);
      const [oldUrl, freshUrl] = created;
      await waitFor(() => {
        expect(revokeObjectURL).toHaveBeenCalledWith(oldUrl);
      });
      expect(KINDS[kind].carouselUrl()).toBe(freshUrl);
      expect(KINDS[kind].previewUrl()).toBeFalsy();
      expect(screen.getByRole("dialog", PICKER)).toBeVisible();

      KINDS[kind].loadedPreview(freshUrl).focus();
      await user.keyboard("{Enter}");
      await waitFor(() => {
        expect(KINDS[kind].previewUrl()).toBe(freshUrl);
      });
      expect(revokeObjectURL).not.toHaveBeenCalledWith(freshUrl);
    },
  );
});
