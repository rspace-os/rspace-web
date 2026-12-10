import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen, waitForElementToBeRemoved, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { server } from "@/__tests__/mswServer";
import { TestFolderTreeExample } from "./FolderTree.story";

const PAGE_SIZE = 20;

const folderRecord = (id: number, name: string, parentFolderId: number | null) => ({
  id,
  globalId: `FL${id}`,
  name,
  created: "2025-01-01T10:00:00.000Z",
  lastModified: "2025-01-15T14:00:00.000Z",
  parentFolderId,
  type: "FOLDER",
  _links: [],
});

/** Serves folder 100's subfolders newest first, as the server lists them, with created folders added to the front. */
function serveParentWithSubfolders(count: number) {
  const subfolders = Array.from({ length: count }, (_, i) => folderRecord(200 + i, `Subfolder ${i + 1}`, 100));
  server.use(
    http.get("/api/v1/folders/tree", () =>
      HttpResponse.json({ totalHits: 1, pageNumber: 0, records: [folderRecord(100, "Parent", null)] }),
    ),
    http.get("/api/v1/folders/tree/100", ({ request }) => {
      const pageNumber = Number(new URL(request.url).searchParams.get("pageNumber") ?? "0");
      return HttpResponse.json({
        totalHits: subfolders.length,
        pageNumber,
        records: subfolders.slice(pageNumber * PAGE_SIZE, (pageNumber + 1) * PAGE_SIZE),
      });
    }),
    http.get("/api/v1/folders/tree/:id", () => HttpResponse.json({ totalHits: 0, pageNumber: 0, records: [] })),
    http.post("/api/v1/folders", async ({ request }) => {
      const { name } = (await request.json()) as { name: string };
      const created = folderRecord(999, name, 100);
      subfolders.unshift(created);
      return HttpResponse.json({ ...created, notebook: false, mediaType: null, pathToRootFolder: null });
    }),
  );
}

describe("FolderTree pagination", () => {
  test("Creating a subfolder keeps the remaining subfolders reachable through Load More", async () => {
    serveParentWithSubfolders(PAGE_SIZE + 1);
    const user = userEvent.setup();
    render(<TestFolderTreeExample />);

    const parent = await screen.findByRole("treeitem", { name: "Parent" });
    const parentContent = parent.querySelector(".MuiTreeItem-content");
    if (!(parentContent instanceof HTMLElement)) throw new Error("Parent tree item has no content element");
    await user.click(parentContent);
    expect(await within(parent).findByText("Subfolder 20")).toBeVisible();

    await user.click(within(parentContent).getByRole("button", { name: "common:folderTree.addSubfolder" }));
    const dialog = await screen.findByRole("dialog", { name: "common:folderTree.createFolder.title" });
    await user.type(within(dialog).getByLabelText("common:folderTree.createFolder.folderName"), "New folder");
    await user.click(within(dialog).getByRole("button", { name: "common:actions.create" }));
    await waitForElementToBeRemoved(dialog);
    expect(within(parent).getByText("New folder")).toBeVisible();

    await user.click(within(parent).getByRole("button", { name: "common:folderTree.loadMore" }));

    expect(await within(parent).findByText("Subfolder 21")).toBeVisible();
    expect(within(parent).getAllByText("Subfolder 20")).toHaveLength(1);
    expect(within(parent).queryByRole("button", { name: "common:folderTree.loadMore" })).not.toBeInTheDocument();
  });
});
