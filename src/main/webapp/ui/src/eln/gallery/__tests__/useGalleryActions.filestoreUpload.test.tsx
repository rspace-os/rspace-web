import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { server } from "@/__tests__/mswServer";
import Alerts from "../../../components/Alerts/Alerts";
import { useGalleryActions } from "../useGalleryActions";

// a new token on every call; a stable reference, as the real hook memoises getToken
const { getToken } = vi.hoisted(() => {
  let tokensIssued = 0;
  return { getToken: (): Promise<string> => Promise.resolve(`token${++tokensIssued}`) };
});
vi.mock("@/hooks/auth/useOauthToken", () => ({
  __esModule: true,
  default: () => ({ getToken }),
}));

type Reply = { status: number; body: object };
let requests: Array<{ authorization: string | null; body: FormData }>;

function replyInTurn(...replies: Array<Reply>) {
  server.use(
    http.post("*/api/v1/gallery/filestores/7/upload", async ({ request }) => {
      requests.push({ authorization: request.headers.get("Authorization"), body: await request.formData() });
      const { status, body } = replies[Math.min(requests.length, replies.length) - 1];
      return HttpResponse.json(body, { status });
    }),
  );
}

function TestingUploadComponent({ files }: { files: ReadonlyArray<File> }) {
  const { uploadFilesToFilestore } = useGalleryActions();
  return (
    <button type="button" onClick={() => void uploadFilesToFilestore(7, "dir/sub", files)}>
      {"click me"}
    </button>
  );
}

async function upload(...names: Array<string>) {
  render(
    <Alerts>
      <TestingUploadComponent files={names.map((n) => new File([n], n))} />
    </Alerts>,
  );
  await userEvent.setup().click(screen.getByRole("button", { name: "click me" }));
}

beforeEach(() => {
  requests = [];
});

describe("uploadFilesToFilestore", () => {
  test("sends one multipart request per file into the filestore folder, each with a fresh token", async () => {
    replyInTurn({ status: 201, body: {} });

    await upload("a.txt", "b.txt");

    expect(await screen.findByText("gallery:actions.upload.success")).toBeVisible();
    expect(requests.map((r) => (r.body.get("file") as File).name)).toEqual(["a.txt", "b.txt"]);
    expect(requests.map((r) => r.body.get("path"))).toEqual(["dir/sub", "dir/sub"]);
    expect(new Set(requests.map((r) => r.authorization)).size).toBe(2);
  });

  test("names each file that failed, with the server's reason", async () => {
    replyInTurn(
      { status: 201, body: {} },
      {
        status: 409,
        body: {
          errors: [
            "The name and its numbered names are all taken in this folder, or the name is too long to add a number",
          ],
        },
      },
    );

    await upload("a.txt", "b.txt");

    const toast = await screen.findByRole("alert");
    expect(toast).toMatchTextContent("gallery:actions.upload.remoteFailed");
    expect(toast).toMatchTextContent(
      "b.txt: The name and its numbered names are all taken in this folder, or the name is too long to add a number",
    );
    expect(toast).not.toMatchTextContent("a.txt:");
  });

  describe("with English text", () => {
    setupRealAppI18n();

    test("tells the user which files were saved under a numbered name", async () => {
      replyInTurn(
        { status: 201, body: { fileInfoDetails: [{ fileName: "dir/sub/a (1).txt", succeeded: true }] } },
        { status: 201, body: { fileInfoDetails: [{ fileName: "dir/sub/b.txt", succeeded: true }] } },
      );

      await upload("a.txt", "b.txt");

      expect(
        await screen.findByText("This name was already taken, so the file was saved as: a.txt → a (1).txt"),
      ).toBeVisible();
      expect(screen.getByText("Successfully uploaded files.")).toBeVisible();
    });

    test("says how many files failed, and still names the renamed ones", async () => {
      replyInTurn(
        { status: 201, body: { fileInfoDetails: [{ fileName: "dir/sub/a (1).txt", succeeded: true }] } },
        { status: 400, body: { errors: ["Upload failed"] } },
      );

      await upload("a.txt", "b.txt");

      expect(
        await screen.findByText("This name was already taken, so the file was saved as: a.txt → a (1).txt"),
      ).toBeVisible();
      expect(screen.getByText("Failed to upload 1 of 2 files.")).toBeVisible();
    });
  });
});
