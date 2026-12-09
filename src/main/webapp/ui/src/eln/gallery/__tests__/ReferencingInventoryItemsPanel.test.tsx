import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { describe, expect, it } from "vitest";
import { server } from "@/__tests__/mswServer";
import materialTheme from "@/theme";
import { ReferencingInventoryItemsPanel } from "../components/ReferencingInventoryItemsPanel";
import type { GalleryFile } from "../useGalleryListing";

const LINKS = "/workspace/getReferencingInventoryItems/GL5";
const ATTACHMENTS = "/workspace/getAttachingInventoryItems/GL5";
const file = { globalId: "GL5" } as GalleryFile;

function renderPanel() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <ThemeProvider theme={materialTheme}>
      <QueryClientProvider client={queryClient}>
        <ReferencingInventoryItemsPanel file={file} />
      </QueryClientProvider>
    </ThemeProvider>,
  );
}

describe("ReferencingInventoryItemsPanel (a file stored in the Gallery)", () => {
  it("lists the items linking and attaching the file, and counts no private items", async () => {
    server.use(
      http.get(LINKS, () =>
        HttpResponse.json({
          referencingItems: [
            { sourceGlobalId: "SA7", sourceName: "Buffer A", sourceType: "SAMPLE", relationType: "IsSourceOf" },
          ],
        }),
      ),
      http.get(ATTACHMENTS, () =>
        HttpResponse.json({
          referencingItems: [{ sourceGlobalId: "IC3", sourceName: "Freezer box", sourceType: "CONTAINER" }],
        }),
      ),
    );

    renderPanel();

    expect(await screen.findByText("Freezer box")).toBeInTheDocument();
    expect(screen.getByText("Buffer A")).toBeInTheDocument();
    expect(screen.getByText("IsSourceOf")).toBeInTheDocument();
    expect(screen.getByText("inventory:fields.link.relatedInventoryItems.attachment")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "SA7" })).toHaveAttribute("href", "/globalId/SA7");
    expect(
      screen.getByRole("heading", { name: "inventory:fields.link.relatedInventoryItems.title" }),
    ).toBeInTheDocument();
    expect(screen.queryByText(/referencingInventoryItems\.privateItems/)).not.toBeInTheDocument();
  });

  it("shows a loading status and no grid until the items arrive", async () => {
    let respond: () => void = () => {};
    const responded = new Promise<void>((resolve) => {
      respond = resolve;
    });
    server.use(
      http.get(LINKS, async () => {
        await responded;
        return HttpResponse.json({ referencingItems: [] });
      }),
      http.get(ATTACHMENTS, () => HttpResponse.json({ referencingItems: [] })),
    );

    renderPanel();

    expect(screen.getByRole("status")).toHaveTextContent("gallery:referencingInventoryItems.loading");
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
    respond();
    expect(await screen.findByText("gallery:referencingInventoryItems.noRows")).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("gallery:referencingInventoryItems.loadedStatus");
  });

  it("shows an empty result as text under the heading, without a grid", async () => {
    server.use(
      http.get(LINKS, () => HttpResponse.json({ referencingItems: [] })),
      http.get(ATTACHMENTS, () => HttpResponse.json({ referencingItems: [] })),
    );

    renderPanel();

    expect(await screen.findByText("gallery:referencingInventoryItems.noRows")).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { name: "inventory:fields.link.relatedInventoryItems.title" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
  });

  it("reports a failed lookup as text, without a grid", async () => {
    server.use(
      http.get(LINKS, () => HttpResponse.json({ message: "boom" }, { status: 500 })),
      http.get(ATTACHMENTS, () => HttpResponse.json({ referencingItems: [] })),
    );

    renderPanel();

    expect(await screen.findByText("gallery:referencingInventoryItems.loadFailed")).toBeInTheDocument();
    expect(screen.queryByText("gallery:referencingInventoryItems.noRows")).not.toBeInTheDocument();
    expect(screen.queryByRole("grid")).not.toBeInTheDocument();
  });
});
