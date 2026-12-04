import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import LazyCompareDialog from "../LazyCompareDialog";

function mkDocument(id: number, name: string) {
  return {
    id,
    name,
    globalId: `SD${id}`,
    form: { id: 1 },
    fields: [{ name: "Data", content: "" }],
    owner: { firstName: "Test", lastName: "User", id: 1, username: "user1" },
    created: "2026-01-01T00:00:00.000Z",
    lastModified: "2026-01-01T00:00:00.000Z",
    signed: false,
    tags: "",
  };
}

function openCompareDialog(ids: ReadonlyArray<string>) {
  act(() => {
    window.dispatchEvent(new CustomEvent("OPEN_COMPARE_DIALOG", { detail: { ids } }));
  });
}

describe("LazyCompareDialog", () => {
  test("opens with the documents of an event fired before the dialog module loads, then handles later events", async () => {
    const user = userEvent.setup();
    server.use(
      oauthTokenHandler(),
      http.get("/session/ajax/analyticsProperties", () => HttpResponse.json({ analyticsEnabled: false })),
      http.get("/api/v1/documents/:id", ({ params }) => {
        const id = Number(params.id);
        return HttpResponse.json(mkDocument(id, `Document ${id}`));
      }),
    );
    render(<LazyCompareDialog />);

    openCompareDialog(["1", "2"]);

    // The first open waits for the lazily loaded dialog module, which pulls in the data grid.
    const dialog = await screen.findByRole("dialog", undefined, { timeout: 20_000 });
    expect(await within(dialog).findByText("Document 1")).toBeInTheDocument();
    expect(within(dialog).getByText("Document 2")).toBeInTheDocument();

    await user.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

    openCompareDialog(["3"]);

    const reopened = await screen.findByRole("dialog");
    expect(await within(reopened).findByText("Document 3")).toBeInTheDocument();
    expect(within(reopened).queryByText("Document 1")).not.toBeInTheDocument();
  }, 30_000);
});
