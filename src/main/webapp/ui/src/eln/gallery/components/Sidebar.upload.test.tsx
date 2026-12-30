import { beforeEach, describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/matchMedia";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { galleryAppShellHandlers } from "@/__tests__/mocks/galleryMocks";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";
import allIntegrationsAreDisabled from "../../apps/__tests__/allIntegrationsAreDisabled.json";
import { DefaultSidebar, S3_FILESTORE_ID, S3FilestoreSidebar } from "./Sidebar.story";

let posts: Array<{ url: string; body: FormData }>;

beforeEach(() => {
  posts = [];
  server.use(
    ...appShellHandlers(),
    ...galleryAppShellHandlers(),
    http.get("/integration/allIntegrations", () => HttpResponse.json(allIntegrationsAreDisabled)),
    http.get("/api/v1/gallery/filesystems", () => HttpResponse.json([])),
    http.post("*", async ({ request }) => {
      posts.push({ url: new URL(request.url).pathname, body: await request.formData() });
      return HttpResponse.json({}, { status: 201 });
    }),
  );
});

async function chooseFileToUpload() {
  // the input's accept="*" is not a pattern user-event understands
  const user = userEvent.setup({ applyAccept: false });
  await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
  const item = await screen.findByRole("menuitem", { name: /gallery:sidebar.uploadFiles/ });
  expect(item).not.toHaveAttribute("aria-disabled", "true");
  await user.upload(
    screen.getByLabelText("gallery:sidebar.uploadFiles", { selector: "input" }),
    new File(["x"], "data.csv"),
  );
}

describe("Upload Files", () => {
  test("Inside an S3 filestore with direct upload, uploads the chosen files to the filestore", async () => {
    render(<S3FilestoreSidebar directUploadEnabled />);

    await chooseFileToUpload();

    await waitFor(() => expect(posts).toHaveLength(1));
    expect(posts[0].url).toBe(`/api/v1/gallery/filestores/${S3_FILESTORE_ID}/upload`);
    expect(posts[0].body.get("path")).toBe("");
  });

  test("In a Gallery folder, uploads the chosen files into that folder", async () => {
    render(<DefaultSidebar />);

    await chooseFileToUpload();

    await waitFor(() => expect(posts).toHaveLength(1));
    expect(posts[0].url).toMatch(/^\/api\/v1\/files/);
    expect(posts[0].body.get("folderId")).not.toBeNull();
  });
});
