import { act, render, screen } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { OPEN_PDF_PREVIEW_DIALOG, PdfPreviewDialogWrapper } from "./PdfPreviewDialog";

vi.mock("@/eln/gallery/components/CallablePdfPreview", async () => {
  const React = await import("react");
  const PdfPreviewContext = React.createContext<(url: string) => void>(() => {});

  function CallablePdfPreview({ children }: { children: React.ReactNode }) {
    const [pdfUrl, setPdfUrl] = React.useState<string | null>(null);

    return (
      <PdfPreviewContext.Provider value={setPdfUrl}>
        {children}
        {pdfUrl && (
          <div role="dialog" aria-label="gallery:callablePdfPreview.title">
            {pdfUrl}
          </div>
        )}
      </PdfPreviewContext.Provider>
    );
  }

  return {
    CallablePdfPreview,
    usePdfPreview: () => ({ openPdfPreview: React.useContext(PdfPreviewContext) }),
  };
});

describe("pdf preview dialog island", () => {
  test("opens the callable PDF preview for PDF files", async () => {
    render(<PdfPreviewDialogWrapper />);

    act(() => {
      window.dispatchEvent(
        new CustomEvent(OPEN_PDF_PREVIEW_DIALOG, {
          detail: {
            documentId: 17,
            revisionId: 4,
            name: "example.pdf",
            fileExtension: "pdf",
            publicView: true,
          },
        }),
      );
    });

    const previewDialog = await screen.findByRole("dialog", { name: "gallery:callablePdfPreview.title" });
    expect(previewDialog).toHaveTextContent("/public/publicView/Streamfile/17?revision=4");
  });

  test("opens the converted document preview for supported files", async () => {
    server.use(
      http.get("/Streamfile/ajax/convert/42", ({ request }) => {
        expect(new URL(request.url).searchParams.get("revision")).toBe("7");
        return HttpResponse.json({ data: "converted-preview.pdf" });
      }),
    );

    render(<PdfPreviewDialogWrapper />);

    act(() => {
      window.dispatchEvent(
        new CustomEvent(OPEN_PDF_PREVIEW_DIALOG, {
          detail: {
            documentId: 42,
            revisionId: 7,
            name: "example.docx",
            fileExtension: "docx",
            publicView: true,
          },
        }),
      );
    });

    const previewDialog = await screen.findByRole("dialog", { name: "gallery:callablePdfPreview.title" });
    expect(previewDialog).toHaveTextContent("/public/publicView/Streamfile/direct/42?fileName=converted-preview.pdf");
  });
  test("shows the localized conversion error from an HTTP failure", async () => {
    server.use(
      http.get("/Streamfile/ajax/convert/42", () =>
        HttpResponse.json({ error: { errorMessages: ["Conversion is busy. Try again shortly."] } }, { status: 429 }),
      ),
    );
    render(<PdfPreviewDialogWrapper />);
    act(() => {
      window.dispatchEvent(
        new CustomEvent(OPEN_PDF_PREVIEW_DIALOG, {
          detail: { documentId: 42, fileExtension: "docx" },
        }),
      );
    });
    expect(await screen.findByText("Conversion is busy. Try again shortly.")).toBeVisible();
    expect(screen.queryByText("Request failed with status code 429")).not.toBeInTheDocument();
  });
});
