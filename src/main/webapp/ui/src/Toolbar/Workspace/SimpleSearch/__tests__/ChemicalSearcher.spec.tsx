import { ThemeProvider } from "@mui/material/styles";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import materialTheme from "@/theme";
import ChemicalSearcher from "../ChemicalSearcher";

// the Ketcher editor is exercised end to end; here it only hands over a structure
vi.mock("../../../../components/Ketcher/KetcherDialog", () => ({
  default: ({ handleInsert }: { handleInsert: (ketcher: { getSmiles: () => Promise<string> }) => void }) => (
    <button type="button" onClick={() => handleInsert({ getSmiles: () => Promise.resolve("c1ccccc1") })}>
      {"Search drawn structure"}
    </button>
  ),
}));

const PAGE_SIZE = 10;

/** Answers every page with a full page of Gallery hits named after their position. */
const respondWith = (totalHitCount: number | null) => {
  const pageNumbers: number[] = [];
  worker.use(
    http.post("/chemical/search", async ({ request }) => {
      const { pageNumber } = (await request.json()) as { pageNumber: number };
      pageNumbers.push(pageNumber);
      return HttpResponse.json({
        chemSearchResultsPage: {
          hits: Array.from({ length: PAGE_SIZE }, (_, i) => {
            const n = pageNumber * PAGE_SIZE + i + 1;
            return {
              globalId: `GL${n}`,
              recordName: `hit ${n}.mol`,
              chemId: n,
              breadcrumb: `/Gallery/Chemistry/hit ${n}.mol`,
              owner: "Ann Owner",
              lastModified: "Wed Nov 18 10:00:00 GMT 2026",
              source: "GALLERY",
            };
          }),
          totalHitCount,
          totalPageCount: totalHitCount === null ? null : Math.ceil(totalHitCount / PAGE_SIZE),
          startHit: pageNumber * PAGE_SIZE,
          endHit: pageNumber * PAGE_SIZE + PAGE_SIZE - 1,
        },
      });
    }),
  );
  return pageNumbers;
};

const searchFirstPage = async () => {
  render(
    <ThemeProvider theme={materialTheme}>
      <ChemicalSearcher isOpen onClose={() => {}} />
    </ThemeProvider>,
  );
  await page.getByRole("button", { name: "Search drawn structure" }).click();
  await expect.element(page.getByRole("link", { name: "Gallery/Chemistry/hit 1.mol" })).toBeVisible();
};

beforeEach(() => {
  window.ketcher = { setMolecule: vi.fn(() => Promise.resolve()) } as unknown as typeof window.ketcher;
});

afterEach(() => {
  cleanup();
});

describe("Workspace chemical search paging", () => {
  test("pages on when the server has not counted the total", async () => {
    const pageNumbers = respondWith(null);
    await searchFirstPage();

    await page.getByRole("button", { name: "Go to next page" }).click();

    await expect.element(page.getByRole("link", { name: "Gallery/Chemistry/hit 11.mol" })).toBeVisible();
    await page.getByRole("button", { name: "Go to next page" }).click();
    await expect.element(page.getByRole("link", { name: "Gallery/Chemistry/hit 21.mol" })).toBeVisible();
    await page.getByRole("button", { name: "Go to next page" }).click();
    await expect.element(page.getByRole("link", { name: "Gallery/Chemistry/hit 31.mol" })).toBeVisible();
    expect(pageNumbers).toEqual([0, 1, 2, 3]);
  });

  test("stops at the last page of a counted total", async () => {
    respondWith(20);
    await searchFirstPage();
    await page.getByRole("button", { name: "Go to next page" }).click();
    await expect.element(page.getByRole("link", { name: "Gallery/Chemistry/hit 11.mol" })).toBeVisible();

    await expect.element(page.getByRole("button", { name: "Go to next page" })).toBeDisabled();
  });
});
