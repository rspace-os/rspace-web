import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import materialTheme from "@/theme";
import { FilestoreLinkedDocumentsPanel } from "../components/LinkedDocumentsPanel";
import { Filestore, RemoteFile } from "../useGalleryListing";

const filestore = new Filestore({
  id: 42,
  name: "My Filestore",
  filesystemId: 10,
  filesystemName: "My Filesystem",
  filesystemType: "SFTP",
  canWrite: false,
  ownerName: "gallery:unknownOwner",
});

const remoteFile = (name: string) =>
  new RemoteFile({
    nfsId: null,
    name,
    folder: false,
    fileSize: 1024,
    modificationDate: undefined,
    path: [filestore],
    logicPath: `42:/XRD/${name}`,
    token: "",
    ownerName: "gallery:unknownOwner",
  });

const panel = (file: RemoteFile, queryClient: QueryClient) => (
  <ThemeProvider theme={materialTheme}>
    <QueryClientProvider client={queryClient}>
      <FilestoreLinkedDocumentsPanel file={file} />
    </QueryClientProvider>
  </ThemeProvider>
);

let queryClient: QueryClient;

beforeEach(() => {
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  // 101 documents per file, named after the file so the two lists cannot be confused
  worker.use(
    http.get("/api/v1/gallery/filestores/42/linkedDocuments", ({ request }) => {
      const prefix = new URL(request.url).searchParams.get("remotePath") === "/XRD/run.dat" ? "Doc" : "Other";
      return HttpResponse.json(
        Array.from({ length: 101 }, (_, i) => ({
          id: i + 1,
          globalId: `SD${i + 1}`,
          name: `${prefix} ${i + 1}`,
          ownerFullName: "Ada Lovelace",
        })),
      );
    }),
  );
});

afterEach(() => {
  cleanup();
});

describe("FilestoreLinkedDocumentsPanel", () => {
  test("pages past the grid's 100-row limit", async () => {
    render(panel(remoteFile("run.dat"), queryClient));
    await expect.element(page.getByText("Doc 100", { exact: true })).toBeVisible();
    // a smaller page size would outlive a switch to an item with 100 rows or fewer, whose
    // footer is hidden, leaving its later pages unreachable
    expect(page.getByText(/rows per page/i).elements()).toHaveLength(0);

    await page.getByRole("button", { name: "Go to next page" }).click();

    await expect.element(page.getByText("Doc 101", { exact: true })).toBeVisible();
  });

  test("opens another selected file on its first page", async () => {
    const other = remoteFile("other.dat");
    const { rerender } = render(panel(other, queryClient));
    await expect.element(page.getByText("Other 1", { exact: true })).toBeVisible();
    rerender(panel(remoteFile("run.dat"), queryClient));
    await expect.element(page.getByText("Doc 100", { exact: true })).toBeVisible();
    await page.getByRole("button", { name: "Go to next page" }).click();
    await expect.element(page.getByText("Doc 101", { exact: true })).toBeVisible();

    rerender(panel(other, queryClient));

    await expect.element(page.getByText("Other 1", { exact: true })).toBeVisible();
    expect(page.getByText("Other 101", { exact: true }).elements()).toHaveLength(0);
  });

  test("shows an empty result as text under the heading, without a grid", async () => {
    worker.use(http.get("/api/v1/gallery/filestores/42/linkedDocuments", () => HttpResponse.json([])));

    render(panel(remoteFile("empty.dat"), queryClient));

    await expect.element(page.getByText("No Linked Documents", { exact: true })).toBeVisible();
    await expect.element(page.getByRole("heading", { name: "Linked Documents" })).toBeVisible();
    expect(page.getByRole("grid").elements()).toHaveLength(0);
    await expect.element(page.getByRole("status")).toHaveTextContent("No linked documents found");
    await expectNoAxeViolations();
  });
});
