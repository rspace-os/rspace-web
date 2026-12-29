import { beforeEach, describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { galleryAppShellHandlers } from "@/__tests__/mocks/galleryMocks";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";
import { S3FilestoreRoot } from "./MainPanel.story";

let posts: Array<{ url: string; body: FormData }>;

beforeEach(() => {
  posts = [];
  server.use(
    ...appShellHandlers(),
    ...galleryAppShellHandlers(),
    http.post("*", async ({ request }) => {
      posts.push({ url: new URL(request.url).pathname, body: await request.formData() });
      return HttpResponse.json({ fileInfoDetails: [{ fileName: "a.txt" }] }, { status: 201 });
    }),
  );
});

describe("dropping files from the computer onto the panel", () => {
  test("inside a filestore without direct upload never uploads them to a Gallery folder", async () => {
    render(<S3FilestoreRoot directUploadEnabled={false} />);

    fireEvent.drop(await screen.findByText("This folder is empty."), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    expect(await screen.findByText("gallery:mainPanel.cannotDropFiles")).toBeVisible();
    expect(posts).toHaveLength(0);
  });

  test("inside a filestore with direct upload but no write access says why nothing is uploaded", async () => {
    render(<S3FilestoreRoot directUploadEnabled canWrite={false} />);

    fireEvent.drop(await screen.findByText("This folder is empty."), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    expect(await screen.findByText("gallery:mainPanel.cannotDropNoWriteAccess")).toBeVisible();
    expect(posts).toHaveLength(0);
  });

  test("inside a filestore with direct upload uploads them into the open folder", async () => {
    render(<S3FilestoreRoot directUploadEnabled />);

    fireEvent.drop(await screen.findByText("This folder is empty."), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    await waitFor(() => expect(posts).toHaveLength(1));
    expect(posts[0].url).toBe("/api/v1/gallery/filestores/42/upload");
    expect(posts[0].body.get("path")).toBe("");
  });

  test("onto a folder card inside a filestore with direct upload uploads them into that folder", async () => {
    render(<S3FilestoreRoot directUploadEnabled folderNames={["docs"]} />);

    fireEvent.drop(await screen.findByText("docs"), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    await waitFor(() => expect(posts).toHaveLength(1));
    expect(posts[0].url).toBe("/api/v1/gallery/filestores/42/upload");
    expect(posts[0].body.get("path")).toBe("/docs");
  });
});
