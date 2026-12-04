import "@/__tests__/__mocks__/muiTransitions";
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { ontologyTagsHandler } from "../../../components/Tags/__tests__/mocks/tagsComboboxMocks";
import TagDialog from "../TagDialog";

describe("TagDialog", () => {
  beforeEach(() => {
    vi.stubGlobal(
      "matchMedia",
      (query: string): Partial<MediaQueryList> => ({
        matches: false,
        media: query,
        addEventListener: () => {},
        removeEventListener: () => {},
      }),
    );
  });
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  test("saves a picked suggestion containing a slash in the stored encoding", async () => {
    const user = userEvent.setup();
    let savedBody: unknown = null;
    server.use(
      http.get("/workspace/getTagsForRecords", () =>
        HttpResponse.json([{ recordId: 1, tagMetaData: "a__rspactags_comma__b" }]),
      ),
      http.get("/session/ajax/analyticsProperties", () => HttpResponse.json({ analyticsEnabled: false })),
      http.get("/userform/ajax/enforcedOntologies", () => HttpResponse.json(false)),
      ontologyTagsHandler({ allTags: ["x/y"], requestedPositions: [] }),
      http.post("/workspace/saveTagsForRecords", async ({ request }) => {
        savedBody = await request.json();
        return HttpResponse.json({});
      }),
    );
    render(<TagDialog />);
    act(() => {
      window.dispatchEvent(new CustomEvent("OPEN_TAG_DIALOG", { detail: { ids: ["1"] } }));
    });

    await screen.findByText("a,b");
    const addTag = screen.getByRole("button", { name: "common:tags.addTag" });
    await waitFor(() => expect(addTag).not.toHaveAttribute("aria-disabled", "true"));
    await user.click(addTag);
    await user.click(await screen.findByRole("option", { name: /^x\/y/ }));
    await user.click(screen.getByRole("button", { name: "common:actions.save" }));

    await waitFor(() =>
      expect(savedBody).toEqual([{ recordId: "1", tagMetaData: "a__rspactags_comma__b,x__rspactags_forsl__y" }]),
    );
  });
});
