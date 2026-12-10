import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import galleryEn from "@/modules/common/i18n/locales/en-US/gallery.json";
import WindowedPdfDocument from "../WindowedPdfDocument";

const PAGE_COUNT = 200;
const documentRenders = vi.hoisted(() => ({ count: 0 }));

/*
 * react-pdf cannot rasterise in jsdom, so the mock Document reports a long
 * document and each mock Page reports a 600x800pt size once mounted. The mock
 * Document also offers a button that follows an internal link to page 150.
 */
vi.mock("react-pdf", async () => {
  const { useEffect } = await import("react");
  type DocumentProps = {
    onLoadSuccess: (pdf: { numPages: number }) => void;
    onItemClick: (item: { pageIndex: number; pageNumber: number }) => void;
    children: React.ReactNode;
  };
  type PageProps = {
    pageNumber: number;
    onLoadSuccess: (page: { pageNumber: number; originalWidth: number; originalHeight: number }) => void;
  };
  return {
    Document: ({ onLoadSuccess, onItemClick, children }: DocumentProps) => {
      documentRenders.count++;
      useEffect(() => {
        onLoadSuccess({ numPages: PAGE_COUNT });
      }, []);
      return (
        <div>
          <button
            type="button"
            aria-label="link to page 150"
            onClick={() => onItemClick({ pageIndex: 149, pageNumber: 150 })}
          />
          {children}
        </div>
      );
    },
    Page: ({ pageNumber, onLoadSuccess }: PageProps) => {
      useEffect(() => {
        onLoadSuccess({ pageNumber, originalWidth: 600, originalHeight: 800 });
      }, []);
      return <p>{`page ${pageNumber}`}</p>;
    },
  };
});

class ControllableIntersectionObserver {
  static latest: ControllableIntersectionObserver | null = null;
  readonly targets: Array<Element> = [];

  constructor(
    private readonly callback: IntersectionObserverCallback,
    readonly options: IntersectionObserverInit,
  ) {
    ControllableIntersectionObserver.latest = this;
  }

  observe(target: Element): void {
    this.targets.push(target);
  }

  unobserve(): void {}

  disconnect(): void {}

  takeRecords(): Array<IntersectionObserverEntry> {
    return [];
  }

  report(pageNumbers: ReadonlyArray<number>, isIntersecting: boolean): void {
    const entries = pageNumbers.map((pageNumber) => ({ target: this.targets[pageNumber - 1], isIntersecting }));
    act(() => {
      this.callback(entries as Array<IntersectionObserverEntry>, this as unknown as IntersectionObserver);
    });
  }
}

class ControllableResizeObserver {
  static latest: ControllableResizeObserver | null = null;

  constructor(private readonly callback: ResizeObserverCallback) {
    ControllableResizeObserver.latest = this;
  }

  observe(): void {}

  unobserve(): void {}

  disconnect(): void {}

  report(): void {
    act(() => {
      this.callback([], this as unknown as ResizeObserver);
    });
  }
}

// jsdom does no layout, so a test sets the sizes that decide which ancestor scrolls.
function setScrollSize(
  element: HTMLElement,
  { clientHeight, scrollHeight }: { clientHeight: number; scrollHeight: number },
) {
  Object.defineProperty(element, "clientHeight", { configurable: true, value: clientHeight });
  Object.defineProperty(element, "scrollHeight", { configurable: true, value: scrollHeight });
}

async function observerForAllPages(): Promise<ControllableIntersectionObserver> {
  await waitFor(() => expect(ControllableIntersectionObserver.latest?.targets).toHaveLength(PAGE_COUNT));
  return ControllableIntersectionObserver.latest as ControllableIntersectionObserver;
}

function renderedPages(): Array<HTMLElement> {
  return screen.queryAllByText(/^page \d+$/);
}

beforeEach(() => {
  ControllableIntersectionObserver.latest = null;
  ControllableResizeObserver.latest = null;
  vi.stubGlobal("IntersectionObserver", ControllableIntersectionObserver);
  vi.stubGlobal("ResizeObserver", ControllableResizeObserver);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("WindowedPdfDocument", () => {
  test("mounts only the pages near the visible area of a long PDF", async () => {
    render(<WindowedPdfDocument file="/long.pdf" scale={1} />);
    const observer = await observerForAllPages();

    observer.report([1, 2], true);

    expect(renderedPages()).toHaveLength(2);
    expect(screen.getByText("page 1")).toBeInTheDocument();
    expect(screen.getByText("page 2")).toBeInTheDocument();
  });

  test("swaps pages in and out as the user scrolls", async () => {
    render(<WindowedPdfDocument file="/long.pdf" scale={1} />);
    const observer = await observerForAllPages();
    observer.report([1, 2], true);

    observer.report([1, 2], false);
    observer.report([150, 151], true);

    expect(renderedPages()).toHaveLength(2);
    expect(screen.getByText("page 150")).toBeInTheDocument();
    expect(screen.queryByText("page 1")).not.toBeInTheDocument();
  });

  test("does not re-render when the observer reports no change in which pages are nearby", async () => {
    render(<WindowedPdfDocument file="/long.pdf" scale={1} />);
    const observer = await observerForAllPages();
    observer.report([1, 2], true);
    const rendersBefore = documentRenders.count;

    observer.report([2], true);
    observer.report([3], false);

    expect(documentRenders.count).toBe(rendersBefore);
  });

  test("measures nearness against the closest scrollable ancestor", async () => {
    render(
      <section aria-label="viewer" style={{ overflowY: "auto" }}>
        <WindowedPdfDocument file="/long.pdf" scale={1} />
      </section>,
    );
    const observer = await observerForAllPages();

    expect(observer.options.root).toBe(screen.getByRole("region", { name: "viewer" }));
  });

  test("measures nearness against an outer scroll container when the closer one grows to fit the pages", async () => {
    render(
      <section aria-label="listing" style={{ overflowY: "auto" }}>
        <section aria-label="preview" style={{ overflowY: "auto" }}>
          <WindowedPdfDocument file="/long.pdf" scale={1} />
        </section>
      </section>,
    );
    await observerForAllPages();
    setScrollSize(screen.getByRole("region", { name: "preview" }), { clientHeight: 160_000, scrollHeight: 160_000 });
    setScrollSize(screen.getByRole("region", { name: "listing" }), { clientHeight: 500, scrollHeight: 160_000 });

    ControllableResizeObserver.latest?.report();

    expect(ControllableIntersectionObserver.latest?.options.root).toBe(screen.getByRole("region", { name: "listing" }));
  });

  test("mounts pages within one scroll container height, measured in pixels", async () => {
    render(
      <section aria-label="viewer" style={{ overflowY: "auto" }}>
        <WindowedPdfDocument file="/long.pdf" scale={1} />
      </section>,
    );
    await observerForAllPages();
    setScrollSize(screen.getByRole("region", { name: "viewer" }), { clientHeight: 450, scrollHeight: 160_000 });

    ControllableResizeObserver.latest?.report();

    expect(ControllableIntersectionObserver.latest?.options.rootMargin).toBe("450px 0px");
  });

  test("reserves the size of unmounted pages from the first page, scaled by zoom", async () => {
    const { rerender } = render(<WindowedPdfDocument file="/long.pdf" scale={1} />);
    const observer = await observerForAllPages();
    const lastPagePlaceholder = observer.targets[PAGE_COUNT - 1];

    observer.report([1], true);
    await waitFor(() => expect(lastPagePlaceholder).toHaveStyle({ minWidth: "600px", minHeight: "800px" }));

    rerender(<WindowedPdfDocument file="/long.pdf" scale={1.5} />);
    expect(lastPagePlaceholder).toHaveStyle({ minWidth: "900px", minHeight: "1200px" });
  });

  test("sizes placeholders to a fixed page width when one is given", async () => {
    render(<WindowedPdfDocument file="/long.pdf" scale={2} width={300} />);
    const observer = await observerForAllPages();
    const lastPagePlaceholder = observer.targets[PAGE_COUNT - 1];

    observer.report([1], true);

    await waitFor(() => expect(lastPagePlaceholder).toHaveStyle({ minWidth: "600px", minHeight: "800px" }));
  });

  test("follows an internal link to a page that is not mounted by scrolling its slot into view", async () => {
    const originalScrollIntoView = Element.prototype.scrollIntoView;
    onTestFinished(() => {
      Element.prototype.scrollIntoView = originalScrollIntoView;
    });
    const scrollIntoView = vi.fn();
    Element.prototype.scrollIntoView = scrollIntoView;
    const user = userEvent.setup();
    render(<WindowedPdfDocument file="/long.pdf" scale={1} />);
    const observer = await observerForAllPages();
    observer.report([1, 2], true);

    await user.click(screen.getByRole("button", { name: "link to page 150" }));

    expect(scrollIntoView).toHaveBeenCalledOnce();
    expect(scrollIntoView.mock.contexts[0]).toBe(observer.targets[149]);
  });

  test("labels each page slot with its position in the document", async () => {
    const { container } = await renderWithRealI18n(<WindowedPdfDocument file="/long.pdf" scale={1} />, {
      resources: { gallery: galleryEn },
      defaultNS: "gallery",
    });
    const observer = await observerForAllPages();
    observer.report([1], true);

    expect(screen.getByRole("group", { name: "Page 1 of 200" })).toHaveTextContent("page 1");
    expect(screen.getByRole("group", { name: "Page 150 of 200" })).toBeEmptyDOMElement();
    await expectAccessible(container);
  });
});
