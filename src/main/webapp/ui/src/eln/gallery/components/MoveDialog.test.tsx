import { afterEach, describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import createAccentedTheme from "@/accentedTheme";
import { ACCENT_COLOR } from "@/assets/branding/rspace/gallery";
import axios from "@/common/axios";
import { LandmarksProvider } from "@/components/LandmarksContext";
import MoveDialog from "./MoveDialog";
import { MoveDialogStory } from "./MoveDialog.story";

const mockAxios = new MockAdapter(axios);

afterEach(() => {
  mockAxios.reset();
});

describe("MoveDialog", () => {
  test("Should request only folders", async () => {
    mockAxios.onGet("/gallery/getUploadedFiles").reply(200, {
      data: {
        parentId: 1,
        items: {
          results: [],
        },
      },
    });

    render(<MoveDialogStory />);

    await screen.findByRole("dialog");

    const getUploadedFilesCalls = mockAxios.history.get.filter(({ url }) => /getUploadedFiles/.test(url ?? ""));
    expect(getUploadedFilesCalls.length).toBeGreaterThan(0);
    const params = getUploadedFilesCalls[0].params as URLSearchParams;
    expect(params.get("foldersOnly")).toBe("true");
  });

  test("Does not keep a destination chosen before the dialog was closed and reopened", async () => {
    const user = userEvent.setup();
    // what TreeView's providers fetch on mount
    mockAxios.onGet("/session/ajax/analyticsProperties").reply(200, { analyticsEnabled: false });
    mockAxios.onGet("/deploymentproperties/ajax/property").reply(200, false);
    mockAxios.onGet("/collaboraOnline/supportedExts").reply(200, {});
    mockAxios.onGet("/officeOnline/supportedExts").reply(200, {});
    // the section's root holds one folder, which is empty
    const destination = {
      id: 7,
      oid: { idString: "GF7" },
      name: "Destination",
      ownerId: 1,
      ownerFullName: "Test User",
      ownerUsername: "test",
      description: null,
      creationDate: 1672531200,
      modificationDate: 1672531200,
      type: "Folder",
      sharedFolder: false,
      systemFolder: false,
      extension: null,
      thumbnailId: null,
      size: 0,
      version: 1,
      originalImageOid: null,
    };
    mockAxios.onGet("/gallery/getUploadedFiles").reply((config) => {
      const atRoot = (config.params as URLSearchParams).get("currentFolderId") === "0";
      const results = atRoot ? [destination] : [];
      return [
        200,
        {
          data: { parentId: 1, items: { totalHits: results.length, totalPages: 1, results } },
          error: null,
          success: true,
          errorMsg: null,
        },
      ];
    });
    const dialog = (open: boolean) => (
      <ThemeProvider theme={createAccentedTheme(ACCENT_COLOR)}>
        <LandmarksProvider>
          <MoveDialog open={open} onClose={() => {}} section="Images" refreshListing={() => Promise.resolve()} />
        </LandmarksProvider>
      </ThemeProvider>
    );
    const destinationRow = async () => {
      const content = (await screen.findByRole("treeitem", { name: /Destination/ })).querySelector(
        ".MuiTreeItem-content",
      );
      if (!(content instanceof HTMLElement)) throw new Error("No tree item content");
      return content;
    };

    const { rerender } = render(dialog(true));
    await user.click(await destinationRow());
    expect(screen.getByRole("treeitem", { name: /Destination/ })).toHaveAttribute("aria-selected", "true");
    rerender(dialog(false));
    rerender(dialog(true));
    await destinationRow();
    await user.click(screen.getByRole("button", { name: /moveDialog\.title/ }));

    expect(await screen.findByText("No folder is selected.")).toBeVisible();
    expect(mockAxios.history.post).toHaveLength(0);
  });
});
