import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import materialTheme from "@/theme";
import { ReferencingInventoryItemsPanel } from "../components/ReferencingInventoryItemsPanel";
import type { GalleryFile } from "../useGalleryListing";

const fileWithItemsNamed = (globalId: string, name: string) => {
  worker.use(
    http.get(`/workspace/getReferencingInventoryItems/${globalId}`, () =>
      HttpResponse.json({
        referencingItems: Array.from({ length: 101 }, (_, i) => ({
          sourceGlobalId: `SA${i + 1}`,
          sourceName: `${name} ${i + 1}`,
          sourceType: "SAMPLE",
          relationType: "IsSourceOf",
        })),
      }),
    ),
    http.get(`/workspace/getAttachingInventoryItems/${globalId}`, () => HttpResponse.json({ referencingItems: [] })),
  );
  return { globalId, key: globalId } as GalleryFile;
};

const panel = (file: GalleryFile, queryClient: QueryClient) => (
  <ThemeProvider theme={materialTheme}>
    <QueryClientProvider client={queryClient}>
      <ReferencingInventoryItemsPanel file={file} />
    </QueryClientProvider>
  </ThemeProvider>
);

let queryClient: QueryClient;

beforeEach(() => {
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
});

afterEach(() => {
  cleanup();
});

describe("ReferencingInventoryItemsPanel", () => {
  test("pages past the grid's 100-row limit and opens another file on its first page", async () => {
    const other = fileWithItemsNamed("GL6", "Other");
    const { rerender } = render(panel(other, queryClient));
    await expect.element(page.getByText("Other 1", { exact: true })).toBeVisible();
    rerender(panel(fileWithItemsNamed("GL5", "Sample"), queryClient));
    await expect.element(page.getByText("Sample 100", { exact: true })).toBeVisible();
    // a smaller page size would outlive a switch to an item with 100 rows or fewer, whose
    // footer is hidden, leaving its later pages unreachable
    expect(page.getByText(/rows per page/i).elements()).toHaveLength(0);

    await page.getByRole("button", { name: "Go to next page" }).click();

    await expect.element(page.getByText("Sample 101", { exact: true })).toBeVisible();

    rerender(panel(other, queryClient));

    await expect.element(page.getByText("Other 1", { exact: true })).toBeVisible();
  });
});
