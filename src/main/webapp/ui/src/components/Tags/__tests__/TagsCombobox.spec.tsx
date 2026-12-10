import { ThemeProvider } from "@mui/material/styles";
import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import { worker } from "@/__tests__/browserMocks";
import materialTheme from "@/theme";
import AddTag from "../AddTag";
import { makeTags, ontologyTagsHandler } from "./mocks/tagsComboboxMocks";
import { TagsComboboxPage } from "./pageObjects/TagsComboboxPage";

const pageObj = new TagsComboboxPage();
let requestedPositions: Array<number>;

beforeEach(() => {
  requestedPositions = [];
  // 50 tags over a 40-per-page window: page 0 has 40 (no end signal), page 1
  // has the last 10. With LOAD_MORE_THRESHOLD=15 the first render does not
  // auto-load page 1, so scrolling is what triggers it.
  worker.use(ontologyTagsHandler({ allTags: makeTags(50), pageSize: 40, requestedPositions }));
});

afterEach(() => {
  cleanup();
});

describe("TagsCombobox (ontologies, paginated)", () => {
  test("cancels the pending filter request when unmounted", async () => {
    const requestedFilters: Array<string> = [];
    worker.use(ontologyTagsHandler({ allTags: makeTags(50), pageSize: 40, requestedPositions, requestedFilters }));
    const { unmount } = render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();

    pageObj.filter("tag-04");
    // Let React commit the new filter, which starts its 300 ms debounce, then unmount before it fires.
    await new Promise((resolve) => requestAnimationFrame(resolve));
    unmount();
    await new Promise((resolve) => setTimeout(resolve, 400));
    expect(requestedFilters).not.toContain("tag-04");
  });

  test.each([
    { pages: "one page", tagCount: 10 },
    { pages: "two pages", tagCount: 50 },
  ])("keeps the first page of suggestions after the debounce fires ($pages)", async ({ tagCount }) => {
    worker.use(ontologyTagsHandler({ allTags: makeTags(tagCount), pageSize: 40, requestedPositions }));
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();

    await new Promise((resolve) => setTimeout(resolve, 500));

    await expect.element(pageObj.option("tag-000")).toBeVisible();
    expect(requestedPositions).not.toContain(1);
  });

  test("never lists a suggestion twice while a new filter loads", async () => {
    worker.use(ontologyTagsHandler({ allTags: makeTags(5), pageSize: 40, requestedPositions }));
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();
    const listings: Array<Array<string>> = [];
    const observer = new MutationObserver(() => {
      listings.push([...document.querySelectorAll("[role=option]")].map((o) => o.getAttribute("data-tag-value") ?? ""));
    });
    observer.observe(document.body, { childList: true, subtree: true });

    pageObj.filter("tag-00");
    await new Promise((resolve) => setTimeout(resolve, 600));
    observer.disconnect();

    expect(listings.filter((values) => new Set(values).size !== values.length)).toEqual([]);
  });

  test("renders virtualised tag options when opened", async () => {
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);

    await pageObj.open();

    await expect.element(pageObj.option("tag-000")).toBeVisible();
    await expect.element(pageObj.option("tag-005")).toBeVisible();
  });

  test("filters server-side as the user types", async () => {
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();

    pageObj.filter("tag-04");

    // The matching page (tag-040..tag-049) is fetched and shown; the previously
    // visible non-matching tag-000 is gone.
    await expect.element(pageObj.option("tag-040")).toBeVisible();
    await expect.element(pageObj.option("tag-000")).not.toBeInTheDocument();
  });

  test("sends the filter with URL syntax characters as typed", async () => {
    const requestedFilters: Array<string> = [];
    worker.use(ontologyTagsHandler({ allTags: makeTags(50), pageSize: 40, requestedPositions, requestedFilters }));
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();

    pageObj.filter("50% A&B #1");

    await expect.poll(() => requestedFilters).toContain("50% A&B #1");
  });

  test.each([
    { suggestions: "one suggestion", filter: "tag-049", focused: "tag-049" },
    { suggestions: "no suggestions", filter: "no-such-tag", focused: null },
  ])("arrow keys stop at the ends of the list ($suggestions)", async ({ filter, focused }) => {
    const errors: Array<unknown> = [];
    const onError = (event: ErrorEvent) => errors.push(event.error);
    window.addEventListener("error", onError);
    onTestFinished(() => window.removeEventListener("error", onError));
    // The app theme styles the keyboard-focused option.
    render(
      <ThemeProvider theme={materialTheme}>
        <AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />
      </ThemeProvider>,
    );
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();
    pageObj.filter(filter);
    await expect.element(pageObj.option("tag-000")).not.toBeInTheDocument();

    for (const key of ["ArrowDown", "ArrowDown", "ArrowUp", "ArrowUp"]) pageObj.pressKey(key);

    if (focused) await expect.element(pageObj.option(focused)).toHaveAttribute("aria-selected", "true");
    expect(errors).toEqual([]);
  });

  test("loads the next page when scrolled near the end (List.onRowsRendered)", async () => {
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();

    // The first render shows page 0 only; page 1 has not been requested yet.
    expect(requestedPositions).not.toContain(1);

    await pageObj.scrollListToBottom();

    // Scrolling near the end triggers a fetch for pos=1, and a page-1 tag near
    // the scrolled position becomes visible.
    await expect.poll(() => requestedPositions, { timeout: 10000 }).toContain(1);
    await expect.element(pageObj.option("tag-040")).toBeVisible();
  });

  test("selecting an option calls onSelection with the chosen tag", async () => {
    const onSelection = vi.fn();
    render(<AddTag onSelection={onSelection} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-003")).toBeVisible();

    await pageObj.selectOption("tag-003");

    await expect.poll(() => onSelection.mock.calls.length).toBeGreaterThan(0);
    expect(onSelection).toHaveBeenCalledWith(expect.objectContaining({ value: "tag-003" }));
  });
});

/*
 * The old filter's request is delayed (keyed `${tagFilter}@${pos}`) so that its
 * response lands after the new filter's suggestions are shown.
 */
describe("TagsCombobox with a slow response for an earlier filter", () => {
  const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
  const shownValues = () =>
    [...document.querySelectorAll("[role=option]")].map((o) => o.getAttribute("data-tag-value") ?? "");

  async function openWithDelays(delays: Record<string, number>) {
    const requestedFilters: Array<string> = [];
    const respondedKeys: Array<string> = [];
    worker.use(
      ontologyTagsHandler({
        allTags: makeTags(100),
        pageSize: 40,
        requestedPositions,
        requestedFilters,
        delays,
        respondedKeys,
      }),
    );
    render(<AddTag onSelection={vi.fn()} value={[]} enforceOntologies={false} />);
    await pageObj.open();
    await expect.element(pageObj.option("tag-000")).toBeVisible();
    const wasRequested = (tagFilter: string, pos: number) =>
      requestedFilters.some((f, i) => f === tagFilter && requestedPositions[i] === pos);
    return { wasRequested, respondedKeys };
  }

  async function requestNextPageOf(
    tagFilter: string,
    { wasRequested, respondedKeys }: Awaited<ReturnType<typeof openWithDelays>>,
  ) {
    pageObj.filter(tagFilter);
    await expect.poll(() => respondedKeys).toContain(`${tagFilter}@0`);
    await sleep(100);
    await pageObj.scrollListToBottom();
    await expect.poll(() => wasRequested(tagFilter, 1)).toBe(true);
  }

  function expectOnlySuggestionsFor(tagFilter: string) {
    const shown = shownValues();
    expect(shown.length).toBeGreaterThan(0);
    expect(shown.filter((v) => !v.includes(tagFilter))).toEqual([]);
  }

  test("keeps the new filter's suggestions when the old filter's next page answers last", async () => {
    const requests = await openWithDelays({ "tag-0@1": 1500 });
    await requestNextPageOf("tag-0", requests);

    pageObj.filter("tag-01");
    await expect.element(pageObj.option("tag-010")).toBeVisible();
    await sleep(2000);

    expectOnlySuggestionsFor("tag-01");
  });

  test("keeps the new filter's suggestions when the old filter's first page answers last", async () => {
    const { wasRequested } = await openWithDelays({ "tag-0@0": 1500 });
    pageObj.filter("tag-0");
    await expect.poll(() => wasRequested("tag-0", 0)).toBe(true);

    pageObj.filter("tag-01");
    await expect.element(pageObj.option("tag-010")).toBeVisible();
    await sleep(2000);

    expectOnlySuggestionsFor("tag-01");
  });

  test("shows the new filter's suggestions when the old filter's next page answers first", async () => {
    const requests = await openWithDelays({ "tag-0@1": 200, "tag-01@0": 800 });
    await requestNextPageOf("tag-0", requests);

    pageObj.filter("tag-01");
    await sleep(2000);

    expectOnlySuggestionsFor("tag-01");
  });
});
