import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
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

beforeEach(() => {
  worker.use(
    http.get("/api/v1/gallery/filestores/42/linkedDocuments", () =>
      HttpResponse.json(
        Array.from({ length: 101 }, (_, i) => ({
          id: i + 1,
          globalId: `SD${i + 1}`,
          name: `Doc ${i + 1}`,
          ownerFullName: "Ada Lovelace",
        })),
      ),
    ),
  );
});

afterEach(() => {
  cleanup();
});

describe("FilestoreLinkedDocumentsPanel", () => {
  test("pages past the grid's 100-row limit", async () => {
    render(
      <ThemeProvider theme={materialTheme}>
        <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
          <FilestoreLinkedDocumentsPanel file={file} />
        </QueryClientProvider>
      </ThemeProvider>,
    );
    await expect.element(page.getByText("Doc 100", { exact: true })).toBeVisible();
    // a smaller page size would outlive a switch to an item with 100 rows or fewer, whose
    // footer is hidden, leaving its later pages unreachable
    expect(page.getByText(/rows per page/i).elements()).toHaveLength(0);

    await page.getByRole("button", { name: "Go to next page" }).click();

    await expect.element(page.getByText("Doc 101", { exact: true })).toBeVisible();
  });
});
