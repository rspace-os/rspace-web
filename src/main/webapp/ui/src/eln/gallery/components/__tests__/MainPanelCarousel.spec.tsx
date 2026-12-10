import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { galleryAppShellHandlers } from "@/__tests__/mocks/galleryMocks";
import { SinglePdf } from "../MainPanel.story";
import multiPageSamplePdf from "./fixtures/multi-page-sample.pdf?url";
import { CarouselPage } from "./pageObjects/CarouselPage";

const MULTI_PAGE_SAMPLE_PAGE_COUNT = 5;

/*
 * The stored view mode opens MainPanel in the carousel, and the PDF downloads
 * as the bytes of a real multi-page sample (served by Vite, which MSW lets
 * through).
 */
let pdfBytes: Promise<ArrayBuffer> | undefined;

// The viewport belongs to the shared browser, so restore it for the next spec file.
let originalViewport: { width: number; height: number } | undefined;
beforeAll(() => {
  originalViewport = { width: window.innerWidth, height: window.innerHeight };
});
afterAll(async () => {
  if (originalViewport) await page.viewport(originalViewport.width, originalViewport.height);
});

beforeEach(async () => {
  await page.viewport(1280, 720);
  // Listed first so they win over galleryAppShellHandlers' empty preferences.
  worker.use(
    http.get("/userform/ajax/preference", () => HttpResponse.json({ GALLERY_VIEW_MODE: { value: "carousel" } })),
    http.get("/api/v1/files/:id/file", async () => {
      pdfBytes ??= fetch(multiPageSamplePdf).then((response) => response.arrayBuffer());
      return new HttpResponse(await pdfBytes, { headers: { "Content-Type": "application/pdf" } });
    }),
    ...galleryAppShellHandlers(),
  );
});

afterEach(() => {
  cleanup();
});

const carousel = new CarouselPage();

describe("MainPanel carousel view", () => {
  test("Mounts only the pages of a long PDF near the visible part of the listing, swapping them on scroll", async () => {
    render(<SinglePdf />);
    await expect.poll(() => carousel.slotCount(0), { timeout: 15000 }).toBe(MULTI_PAGE_SAMPLE_PAGE_COUNT);
    await expect.poll(() => carousel.mountedPageNumbers(0), { timeout: 15000 }).toContain(1);
    await carousel.settle();

    expect(carousel.mountedPageNumbers(0)).not.toContain(MULTI_PAGE_SAMPLE_PAGE_COUNT);

    carousel.scrollToLastPage(0);

    await expect.poll(() => carousel.mountedPageNumbers(0)).toContain(MULTI_PAGE_SAMPLE_PAGE_COUNT);
    expect(carousel.mountedPageNumbers(0)).not.toContain(1);
  });
});
