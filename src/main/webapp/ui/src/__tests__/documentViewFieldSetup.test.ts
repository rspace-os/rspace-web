import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { describe, expect, it, vi } from "vitest";

type Selection = { selector: string };

/** A jQuery stand-in whose selections only remember their selector; every other method chains. */
function fakeJquery() {
  const select = (selector: string): Selection =>
    new Proxy(
      { selector },
      {
        get: (target, property) => {
          if (property === "selector") return target.selector;
          if (property === "find") return (child: string) => select(`${selector} ${child}`);
          return () => select(selector);
        },
      },
    );
  return (target: unknown) => select(typeof target === "string" ? target : "document");
}

function loadDocumentView() {
  const page = new EventTarget();
  const globals = {
    $: fakeJquery(),
    document: page,
    window: { matchMedia: () => ({ matches: false }) },
    CustomEvent,
    updateAttachmentDivs: vi.fn(),
    updateInternalLinks: vi.fn(),
    updateEmbedIframes: vi.fn(),
    addImagePreviewToChems: vi.fn(),
    applyCodeSampleHighlights: vi.fn(),
    updateMediaFileThumbnails: vi.fn<(scope: Selection) => void>(),
    addDownloadButtonToTables: vi.fn<(tables: Selection) => void>(),
    populatePhotoswipeImageArray: vi.fn<(images: Selection) => void>(),
  };
  const source = readFileSync(resolve(__dirname, "../../../scripts/pages/workspace/editor/documentView.js"), "utf8");
  const updateField = runInNewContext(`${source}\n;updateRichTextViewModeContent`, globals) as (
    textFieldId: string,
    html: string,
  ) => void;
  return { page, globals, updateField };
}

describe("document view text field set-up", () => {
  it("rebuilds the gallery once per image replacement, however often fields were placed", () => {
    const { page, globals, updateField } = loadDocumentView();
    updateField("rtf_1", "<p>first</p>");
    updateField("rtf_2", "<p>second</p>");
    updateField("rtf_1", "<p>first, saved</p>");
    updateField("rtf_1", "<p>first, saved again</p>");

    page.dispatchEvent(new Event("images-replaced"));

    expect(globals.populatePhotoswipeImageArray).toHaveBeenCalledTimes(1);
    expect(globals.populatePhotoswipeImageArray.mock.calls[0][0].selector).toBe(
      "img.imageDropped, img.sketch, img.chem",
    );
  });

  it("rebuilds the gallery when the first placed field replaces its images synchronously", () => {
    const { page, globals, updateField } = loadDocumentView();
    page.addEventListener("document-placed", () => page.dispatchEvent(new Event("images-replaced")));

    updateField("rtf_1", "<p>first</p>");

    expect(globals.populatePhotoswipeImageArray).toHaveBeenCalledTimes(1);
  });

  it("limits thumbnail and table set-up to the placed field", () => {
    const { globals, updateField } = loadDocumentView();
    updateField("rtf_7", "<p>field</p>");

    expect(globals.updateMediaFileThumbnails.mock.calls.map(([scope]) => scope.selector)).toEqual(["#div_rtf_7"]);
    expect(globals.addDownloadButtonToTables.mock.calls.map(([tables]) => tables.selector)).toEqual([
      "#div_rtf_7 table",
    ]);
  });
});
