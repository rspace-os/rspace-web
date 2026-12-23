import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { describe, expect, it } from "vitest";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import { server } from "@/__tests__/mswServer";
import galleryCatalog from "@/modules/common/i18n/locales/en-US/gallery.json";
import materialTheme from "@/theme";
import { LinkedDocumentsPanel } from "../components/LinkedDocumentsPanel";
import { galleryQueryKeys } from "../queries";
import type { GalleryFile } from "../useGalleryListing";

const file = { id: 42 } as GalleryFile;

function renderPanel(
  galleryFile: GalleryFile,
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  return render(
    <ThemeProvider theme={materialTheme}>
      <QueryClientProvider client={queryClient}>
        <LinkedDocumentsPanel file={galleryFile} />
      </QueryClientProvider>
    </ThemeProvider>,
  );
}

describe("LinkedDocumentsPanel", () => {
  it("does not show the no-rows label when only private linked documents exist", async () => {
    server.use(
      http.get("/gallery/ajax/getLinkedDocuments/42", () =>
        HttpResponse.json({
          data: [{ ownerFullName: "Grace Hopper" }],
          error: null,
          success: true,
        }),
      ),
    );

    renderPanel(file);

    // the per-owner private count renders...
    await screen.findByText(/linkedDocumentsPanel\.privateDocs/);
    // ...so the empty-state label must not simultaneously claim there are no linked documents
    expect(screen.queryByText(/linkedDocumentsPanel\.noRows/)).not.toBeInTheDocument();
    expect(screen.getAllByText(/linkedDocumentsPanel\.privateDocs/)).toHaveLength(1);
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
  });

  it("shows a loading status and no grid until the documents arrive, then lists them", async () => {
    let respond: () => void = () => {};
    const responded = new Promise<void>((resolve) => {
      respond = resolve;
    });
    server.use(
      http.get("/gallery/ajax/getLinkedDocuments/42", async () => {
        await responded;
        return HttpResponse.json({
          data: [{ id: 7, oid: { idString: "SD7" }, name: "Experiment notes", ownerFullName: "Ada Lovelace" }],
          error: null,
          success: true,
        });
      }),
    );

    renderPanel(file);

    expect(screen.getByRole("status")).toHaveTextContent("gallery:linkedDocumentsPanel.loading");
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
    respond();
    const grid = await screen.findByRole("grid");
    expect(within(grid).getByText("Experiment notes")).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("gallery:linkedDocumentsPanel.loadedStatus");
  });

  it("keeps cached rows in the grid during a refetch and announces nothing", async () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    server.use(
      http.get("/gallery/ajax/getLinkedDocuments/42", () =>
        HttpResponse.json({
          data: [{ id: 7, oid: { idString: "SD7" }, name: "Cached notes", ownerFullName: "Ada Lovelace" }],
          error: null,
          success: true,
        }),
      ),
    );
    const { unmount } = renderPanel(file, queryClient);
    await screen.findByRole("grid");
    unmount();
    let refetchStarted: () => void = () => {};
    const refetching = new Promise<void>((resolve) => {
      refetchStarted = resolve;
    });
    server.use(
      http.get("/gallery/ajax/getLinkedDocuments/42", async () => {
        refetchStarted();
        await new Promise(() => {});
        return HttpResponse.json({ data: [], error: null, success: true });
      }),
    );
    // reselecting the file mounts a new panel over the cached rows, then they refetch
    renderPanel(file, queryClient);
    void queryClient.invalidateQueries({ queryKey: galleryQueryKeys.linkedDocuments("42") });
    await refetching;

    expect(within(screen.getByRole("grid")).getByText("Cached notes")).toBeInTheDocument();
    expect(screen.getByRole("status")).toBeEmptyDOMElement();
  });

  it("shows an empty result as text under the heading, without a grid", async () => {
    server.use(
      http.get("/gallery/ajax/getLinkedDocuments/42", () =>
        HttpResponse.json({ data: [], error: null, success: true }),
      ),
    );

    renderPanel(file);

    expect(await screen.findByText("gallery:linkedDocumentsPanel.noRows")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "gallery:linkedDocumentsPanel.heading" })).toBeInTheDocument();
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
    expect(screen.queryByText(/linkedDocumentsPanel\.privateDocs/)).not.toBeInTheDocument();
  });

  it("reports a failed lookup as text without a grid, and announces the failure", async () => {
    let respond: () => void = () => {};
    const responded = new Promise<void>((resolve) => {
      respond = resolve;
    });
    server.use(
      http.get("/gallery/ajax/getLinkedDocuments/42", async () => {
        await responded;
        return HttpResponse.json({ message: "boom" }, { status: 500 });
      }),
    );

    renderPanel(file);

    expect(screen.getByRole("status")).toHaveTextContent("gallery:linkedDocumentsPanel.loading");
    respond();
    expect(await screen.findByText("gallery:linkedDocumentsPanel.loadFailed")).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("gallery:linkedDocumentsPanel.loadFailedStatus");
    expect(screen.queryByText("gallery:linkedDocumentsPanel.noRows")).not.toBeInTheDocument();
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
  });

  // The suite runs i18n in cimode, where t() returns the bare key, so these render through a
  // real English i18n instance instead: the ICU plural and the ownerFullName interpolation in
  // linkedDocumentsPanel.privateDocs are only actually formatted this way.
  describe("private-row wording (real i18n)", () => {
    async function renderPanelWithRealI18n(galleryFile: GalleryFile) {
      const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
      return renderWithRealI18n(
        <QueryClientProvider client={queryClient}>
          <LinkedDocumentsPanel file={galleryFile} />
        </QueryClientProvider>,
        { resources: { gallery: galleryCatalog }, defaultNS: "gallery" },
      );
    }

    it("names an unknown owner rather than trailing off after 'belonging to'", async () => {
      // splitLinkedRecords buckets a row with no ownerFullName under "", which would otherwise
      // render as "1 private doc belonging to " and use "" as the React key
      server.use(
        http.get("/gallery/ajax/getLinkedDocuments/42", () =>
          HttpResponse.json({ data: [{}], error: null, success: true }),
        ),
      );

      await renderPanelWithRealI18n(file);

      expect(await screen.findByText("1 private doc belonging to an unknown user")).toBeInTheDocument();
    });

    it("pluralises the per-owner private count", async () => {
      server.use(
        http.get("/gallery/ajax/getLinkedDocuments/42", () =>
          HttpResponse.json({
            data: [{ ownerFullName: "Grace Hopper" }, { ownerFullName: "Grace Hopper" }],
            error: null,
            success: true,
          }),
        ),
      );

      await renderPanelWithRealI18n(file);

      expect(await screen.findByText("2 private docs belonging to Grace Hopper")).toBeInTheDocument();
      // the owner counts appear once; the status only gives the total
      expect(screen.getByRole("status")).toHaveTextContent("2 linked documents found");
    });
  });
});
