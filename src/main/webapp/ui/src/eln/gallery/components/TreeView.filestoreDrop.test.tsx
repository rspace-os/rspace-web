import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { galleryAppShellHandlers } from "@/__tests__/mocks/galleryMocks";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";
import { Filestore, RemoteFile } from "../useGalleryListing";
import { TreeViewWithFiles } from "./TreeView.story";

describe("dropping files from the computer", () => {
  test("onto a folder of a direct-upload S3 filestore uploads them into that folder", async () => {
    const posts: Array<{ url: string; body: FormData }> = [];
    server.use(
      ...appShellHandlers(),
      ...galleryAppShellHandlers(),
      http.post("*", async ({ request }) => {
        posts.push({ url: new URL(request.url).pathname, body: await request.formData() });
        return HttpResponse.json({ fileInfoDetails: [{ fileName: "docs/a.txt" }] }, { status: 201 });
      }),
    );
    const filestore = new Filestore({
      id: 42,
      name: "My Filestore",
      filesystemId: 10,
      filesystemName: "My S3 Filesystem",
      filesystemType: "S3",
      canWrite: true,
      directUploadEnabled: true,
      ownerName: "gallery:unknownOwner",
    });
    const folder = new RemoteFile({
      nfsId: null,
      name: "docs",
      folder: true,
      fileSize: 0,
      modificationDate: new Date(),
      path: [filestore],
      logicPath: "42:/docs",
      token: "",
      ownerName: "gallery:unknownOwner",
    });
    render(<TreeViewWithFiles files={[folder]} />);

    fireEvent.drop(await screen.findByRole("treeitem", { name: /docs/ }), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    await waitFor(() => expect(posts).toHaveLength(1));
    expect(posts[0].url).toBe("/api/v1/gallery/filestores/42/upload");
    expect(posts[0].body.get("path")).toBe("/docs");
  });
});
