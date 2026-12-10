import React from "react";
import { useTranslation } from "react-i18next";
import { Document, type DocumentProps, Page, type PageProps } from "react-pdf";
import { incrementForever, take } from "../../../util/iterators";
import "react-pdf/dist/Page/TextLayer.css";
import "react-pdf/dist/Page/AnnotationLayer.css";

type PageSize = { width: number; height: number };

/*
 * US Letter, in PDF points. Only used to size placeholders until a page of the
 * document has loaded and reported its real size.
 */
const FALLBACK_PAGE_SIZE: PageSize = { width: 612, height: 792 };

/*
 * The closest ancestor that clips the pages and scrolls them. An ancestor that
 * is set to scroll but has grown to fit the pages clips nothing, so the search
 * carries on past it. When no ancestor overflows, as with a short document,
 * the closest scrollable one is used.
 */
function findScrollContainer(element: HTMLElement): HTMLElement | null {
  let closestScrollable: HTMLElement | null = null;
  for (let node = element.parentElement; node; node = node.parentElement) {
    const { overflowY } = window.getComputedStyle(node);
    if (overflowY !== "auto" && overflowY !== "scroll") continue;
    if (node.scrollHeight > node.clientHeight) return node;
    closestScrollable ??= node;
  }
  return closestScrollable;
}

type WindowedPdfDocumentProps = {
  file: string;
  scale: number;

  /**
   * The width of each page at a scale of 1, in CSS pixels. When omitted, each
   * page is rendered at its own size.
   */
  width?: number;
};

function WindowedPages({ file, scale, width }: WindowedPdfDocumentProps): React.ReactNode {
  const { t } = useTranslation("gallery");
  const [numPages, setNumPages] = React.useState(0);
  const [pageSizes, setPageSizes] = React.useState<ReadonlyMap<number, PageSize>>(new Map());
  const [nearbyPages, setNearbyPages] = React.useState<ReadonlySet<number>>(new Set());
  const pagesRef = React.useRef<HTMLDivElement>(null);

  React.useEffect(() => {
    const container = pagesRef.current;
    if (!container) return;
    const slots = Array.from(container.children);
    const pageNumberBySlot = new Map(slots.map((slot, index) => [slot, index + 1]));

    function updateNearbyPages(entries: Array<IntersectionObserverEntry>) {
      setNearbyPages((previous) => {
        const next = new Set(previous);
        for (const entry of entries) {
          const pageNumber = pageNumberBySlot.get(entry.target);
          if (pageNumber === undefined) continue;
          if (entry.isIntersecting) next.add(pageNumber);
          else next.delete(pageNumber);
        }
        // keeps the same set when membership is unchanged, so the slots do not re-render
        if (next.size === previous.size && [...next].every((pageNumber) => previous.has(pageNumber))) return previous;
        return next;
      });
    }

    /*
     * Pages within one scroll container height above or below its visible
     * area are mounted, so the next page is usually painted before it scrolls
     * into view. The margin is in pixels because rootMargin resolves
     * percentages against the root's width, even for the top and bottom.
     * Zooming, resizing and showing a hidden preview can change which
     * ancestor scrolls and how tall it is, so both are checked again whenever
     * the pages or that ancestor resize.
     */
    let intersectionObserver: IntersectionObserver | null = null;
    let observedRoot: HTMLElement | null = null;
    let observedHeight = 0;
    const observeFromScrollContainer = () => {
      const root = findScrollContainer(container);
      const height = root?.clientHeight ?? window.innerHeight;
      if (intersectionObserver && root === observedRoot && height === observedHeight) return;
      if (root !== observedRoot) {
        if (observedRoot) resizeObserver.unobserve(observedRoot);
        if (root) resizeObserver.observe(root);
      }
      observedRoot = root;
      observedHeight = height;
      intersectionObserver?.disconnect();
      intersectionObserver = new IntersectionObserver(updateNearbyPages, { root, rootMargin: `${height}px 0px` });
      for (const slot of slots) intersectionObserver.observe(slot);
    };
    const resizeObserver = new ResizeObserver(observeFromScrollContainer);
    resizeObserver.observe(container);
    observeFromScrollContainer();
    window.addEventListener("resize", observeFromScrollContainer);
    return () => {
      window.removeEventListener("resize", observeFromScrollContainer);
      resizeObserver.disconnect();
      intersectionObserver?.disconnect();
    };
  }, [numPages]);

  const recordPageSize: PageProps["onLoadSuccess"] = ({ pageNumber, originalWidth, originalHeight }) => {
    setPageSizes((previous) => {
      const known = previous.get(pageNumber);
      if (known?.width === originalWidth && known.height === originalHeight) return previous;
      return new Map(previous).set(pageNumber, { width: originalWidth, height: originalHeight });
    });
  };

  /*
   * react-pdf follows internal links by scrolling to the target Page, which
   * only works for mounted pages. Scrolling the target's slot into view mounts
   * it instead.
   */
  const scrollToLinkTarget: DocumentProps["onItemClick"] = ({ pageIndex }) => {
    pagesRef.current?.children.item(pageIndex)?.scrollIntoView();
  };

  /*
   * Mirrors react-pdf's own sizing: a fixed width overrides the page's natural
   * width, and scale applies on top of that.
   */
  function renderedSize(size: PageSize): PageSize {
    const pageScale = (width ? width / size.width : 1) * scale;
    return { width: size.width * pageScale, height: size.height * pageScale };
  }

  /*
   * Pages that have not loaded yet are assumed to be the same size as the
   * first page, which is right for the vast majority of documents.
   */
  const estimatedSize = pageSizes.get(1) ?? FALLBACK_PAGE_SIZE;

  return (
    <Document
      suspense={false}
      file={file}
      onItemClick={scrollToLinkTarget}
      onLoadSuccess={({ numPages: loadedNumPages }) => setNumPages(loadedNumPages)}
    >
      <div ref={pagesRef}>
        {[...take(incrementForever(), numPages)].map((index) => {
          const pageNumber = index + 1;
          const { width: minWidth, height: minHeight } = renderedSize(pageSizes.get(pageNumber) ?? estimatedSize);
          return (
            // biome-ignore lint/a11y/useSemanticElements: a page is not a set of form controls, so <fieldset> does not fit
            <div
              key={pageNumber}
              data-page-slot={pageNumber}
              role="group"
              aria-label={t("windowedPdfDocument.pageLabel", { pageNumber, pageCount: numPages })}
              style={{ minWidth, minHeight, backgroundColor: "white" }}
            >
              {nearbyPages.has(pageNumber) && (
                <Page pageNumber={pageNumber} width={width} scale={scale} onLoadSuccess={recordPageSize} />
              )}
            </div>
          );
        })}
      </div>
    </Document>
  );
}

/**
 * Renders a PDF as a vertical stack of pages, but only mounts the pages that
 * are in or near the visible area of the ancestor that scrolls them. Every
 * other page is an empty placeholder of the same size, so the scroll height
 * matches the full document and scrolling does not jump as pages mount and
 * unmount.
 */
export default function WindowedPdfDocument(props: WindowedPdfDocumentProps): React.ReactNode {
  // Remount on a new file so page sizes and visibility do not carry over.
  return <WindowedPages key={props.file} {...props} />;
}
