import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import i18n from "../../../modules/common/i18n";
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
  test("shows progress while the dialog module loads, opens with the latest request, then handles later events", async () => {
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

    openCompareDialog(["1"]);
    // The first open waits for the lazily loaded dialog module, which pulls in the data grid.
    expect(screen.getByRole("progressbar", { name: i18n.t("common:loading") })).toBeInTheDocument();
    // The user changes their selection and clicks Compare again before the module has loaded.
    openCompareDialog(["2", "3"]);

    const dialog = await screen.findByRole("dialog", undefined, { timeout: 20_000 });
    expect(await within(dialog).findByText("Document 2")).toBeInTheDocument();
    expect(within(dialog).getByText("Document 3")).toBeInTheDocument();
    expect(within(dialog).queryByText("Document 1")).not.toBeInTheDocument();
    expect(screen.queryByRole("progressbar", { name: i18n.t("common:loading") })).not.toBeInTheDocument();

    await user.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

    openCompareDialog(["4"]);

    const reopened = await screen.findByRole("dialog");
    expect(await within(reopened).findByText("Document 4")).toBeInTheDocument();
    expect(within(reopened).queryByText("Document 2")).not.toBeInTheDocument();
  }, 30_000);
});
