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

const file = { globalId: "GL5" } as GalleryFile;

beforeEach(() => {
  worker.use(
    http.get("/workspace/getReferencingInventoryItems/GL5", () =>
      HttpResponse.json({
        referencingItems: Array.from({ length: 101 }, (_, i) => ({
          sourceGlobalId: `SA${i + 1}`,
          sourceName: `Sample ${i + 1}`,
          sourceType: "SAMPLE",
          relationType: "IsSourceOf",
        })),
      }),
    ),
    http.get("/workspace/getAttachingInventoryItems/GL5", () => HttpResponse.json({ referencingItems: [] })),
  );
});

afterEach(() => {
  cleanup();
});

describe("ReferencingInventoryItemsPanel", () => {
  test("pages past the grid's 100-row limit", async () => {
    render(
      <ThemeProvider theme={materialTheme}>
        <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
          <ReferencingInventoryItemsPanel file={file} />
        </QueryClientProvider>
      </ThemeProvider>,
    );
    await expect.element(page.getByText("Sample 100", { exact: true })).toBeVisible();
    // a smaller page size would outlive a switch to an item with 100 rows or fewer, whose
    // footer is hidden, leaving its later pages unreachable
    expect(page.getByText(/rows per page/i).elements()).toHaveLength(0);

    await page.getByRole("button", { name: "Go to next page" }).click();

    await expect.element(page.getByText("Sample 101", { exact: true })).toBeVisible();
  });
});
