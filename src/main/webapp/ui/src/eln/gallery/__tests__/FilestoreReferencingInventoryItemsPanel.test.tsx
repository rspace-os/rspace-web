import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import { captureRequests } from "@/__tests__/mswRequestCapture";
import { server } from "@/__tests__/mswServer";
import galleryCatalog from "@/modules/common/i18n/locales/en-US/gallery.json";
import inventoryCatalog from "@/modules/common/i18n/locales/en-US/inventory.json";
import materialTheme from "@/theme";
import { FilestoreReferencingInventoryItemsPanel } from "../components/ReferencingInventoryItemsPanel";
import { galleryQueryKeys } from "../queries";
import { Filestore, RemoteFile } from "../useGalleryListing";

const ENDPOINT = "/api/v1/gallery/filestores/42/linkedDocuments";
const HEADING = "inventory:fields.link.relatedInventoryItems.title";
const NO_ROWS = "gallery:referencingInventoryItems.noRows";
const LOAD_FAILED = "gallery:referencingInventoryItems.loadFailed";

// an SFTP filestore, so an S3-only gate anywhere on the path would show up here
const filestore = new Filestore({
  id: 42,
  name: "My Filestore",
  filesystemId: 10,
  filesystemName: "My Filesystem",
  filesystemType: "SFTP",
  canWrite: false,
  ownerName: "gallery:unknownOwner",
});

const file = new RemoteFile({
  nfsId: null,
  name: "run.dat",
  folder: false,
  fileSize: 1024,
  modificationDate: undefined,
  path: [filestore],
  logicPath: "42:/XRD/run.dat",
  token: "",
  ownerName: "gallery:unknownOwner",
});

const DOC = { id: 11, globalId: "SD11", name: "Doc one", ownerFullName: "Ada Lovelace", type: "DOCUMENT" };
const sample = (relationType: string) => ({
  id: 7,
  globalId: "SA7",
  name: "Buffer A",
  ownerFullName: "Ada Lovelace",
  type: "SAMPLE",
  relationType,
});

const newQueryClient = () => new QueryClient({ defaultOptions: { queries: { retry: false } } });

function withProviders(ui: ReactNode, queryClient = newQueryClient()) {
  return (
    <ThemeProvider theme={materialTheme}>
      <QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>
    </ThemeProvider>
  );
}

describe("FilestoreReferencingInventoryItemsPanel", () => {
  it("lists readable items by name, one row per relation, with a Global ID link to the item", async () => {
    server.use(http.get(ENDPOINT, () => HttpResponse.json([DOC, sample("IsSourceOf"), sample("References")])));

    render(withProviders(<FilestoreReferencingInventoryItemsPanel file={file} />));

    expect(await screen.findByText("IsSourceOf")).toBeInTheDocument();
    expect(screen.getByText("References")).toBeInTheDocument();
    expect(screen.getAllByText("Buffer A")).toHaveLength(2);
    expect(screen.getByRole("heading", { name: HEADING })).toBeInTheDocument();
    for (const column of ["name", "relation", "globalId"]) {
      expect(
        screen.getByRole("columnheader", { name: `inventory:fields.link.relatedInventoryItems.columns.${column}` }),
      ).toBeInTheDocument();
    }
    const links = screen.getAllByRole("link", { name: "SA7" });
    expect(links).toHaveLength(2);
    expect(links[0]).toHaveAttribute("href", "/globalId/SA7");
    expect(screen.queryByText("Doc one")).not.toBeInTheDocument();
  });

  it("summarises the items the viewer cannot read per owner, in English", async () => {
    server.use(
      http.get(ENDPOINT, () =>
        HttpResponse.json([
          { ownerFullName: "Grace Hopper", type: "INSTRUMENT" },
          { ownerFullName: "Grace Hopper", type: "SAMPLE" },
          { type: "CONTAINER" },
          { ownerFullName: "Grace Hopper", type: "DOCUMENT" },
        ]),
      ),
    );

    await renderWithRealI18n(withProviders(<FilestoreReferencingInventoryItemsPanel file={file} />), {
      resources: { gallery: galleryCatalog, inventory: inventoryCatalog },
      defaultNS: "inventory",
    });

    expect(await screen.findByText("2 private items belonging to Grace Hopper")).toBeInTheDocument();
    expect(screen.getByText("1 private item belonging to an unknown user")).toBeInTheDocument();
    expect(screen.queryByText("No related inventory items")).not.toBeInTheDocument();
  });

  it("says no item links the file when only documents do", async () => {
    const queryClient = newQueryClient();
    server.use(http.get(ENDPOINT, () => HttpResponse.json([DOC])));

    render(withProviders(<FilestoreReferencingInventoryItemsPanel file={file} />, queryClient));

    // the stub shows the empty label while loading too, so wait for the response itself
    await waitFor(() =>
      expect(queryClient.getQueryState(galleryQueryKeys.filestoreLinkedDocuments("42", "/XRD/run.dat"))?.status).toBe(
        "success",
      ),
    );
    expect(screen.getByText(NO_ROWS)).toBeInTheDocument();
    expect(screen.queryByText("Doc one")).not.toBeInTheDocument();
    expect(screen.queryByText(/referencingInventoryItems\.privateItems/)).not.toBeInTheDocument();
  });

  it("reports a failed request as text and keeps the heading", async () => {
    server.use(http.get(ENDPOINT, () => HttpResponse.json({ message: "boom" }, { status: 500 })));

    render(withProviders(<FilestoreReferencingInventoryItemsPanel file={file} />));

    expect(await screen.findByText(LOAD_FAILED)).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: HEADING })).toBeInTheDocument();
    expect(screen.queryByText(NO_ROWS)).not.toBeInTheDocument();
  });

  it("follows Linked Documents in a filestore item's Info panel, from the same request", async () => {
    const requests = captureRequests("get", ENDPOINT, () => HttpResponse.json([DOC, sample("IsSourceOf")]));

    render(withProviders(file.linkedDocuments));

    expect(await screen.findByText("Buffer A")).toBeInTheDocument();
    const grids = screen.getAllByRole("grid");
    expect(grids).toHaveLength(2);
    const [documentsGrid, itemsGrid] = grids;
    expect(within(documentsGrid).getByText("Doc one")).toBeInTheDocument();
    expect(within(documentsGrid).queryByText("Buffer A")).not.toBeInTheDocument();
    expect(within(itemsGrid).getByText("Buffer A")).toBeInTheDocument();
    expect(within(itemsGrid).queryByText("Doc one")).not.toBeInTheDocument();
    expect(requests).toHaveLength(1);
  });

  it("reports a failed lookup in both sections, each with its own label", async () => {
    server.use(http.get(ENDPOINT, () => HttpResponse.json({ message: "boom" }, { status: 500 })));

    render(withProviders(file.linkedDocuments));

    expect(await screen.findByText(LOAD_FAILED)).toBeInTheDocument();
    expect(screen.getByText("gallery:linkedDocumentsPanel.loadFailed")).toBeInTheDocument();
  });

  it("lists the item of a file linked only from Inventory, under an empty Linked Documents", async () => {
    server.use(http.get(ENDPOINT, () => HttpResponse.json([sample("IsSourceOf")])));

    render(withProviders(file.linkedDocuments));

    expect(await screen.findByText("Buffer A")).toBeInTheDocument();
    // only the populated section mounts a grid; the empty one says so in text
    const grids = screen.getAllByRole("grid");
    expect(grids).toHaveLength(1);
    expect(within(grids[0]).getByText("Buffer A")).toBeInTheDocument();
    expect(screen.getByText("gallery:linkedDocumentsPanel.noRows")).toBeInTheDocument();
  });
});
