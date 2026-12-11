import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { expectAccessible } from "@/__tests__/accessibility";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import axios from "@/common/axios";
import { emptyShareListingHandler, raidIntegrationInfoHandler } from "../__tests__/mocks/raidIntegrationMocks";
import {
  ActionsMenuInWritableS3Filestore,
  ActionsMenuWithEditableImageAndOtherImage,
  ActionsMenuWithFolder,
  ActionsMenuWithImageThatCannotBeOpened,
  ActionsMenuWithMixedSelection,
  ActionsMenuWithMultipleSnippets,
  ActionsMenuWithNonFolder,
  ActionsMenuWithNoSelection,
  ActionsMenuWithSnippet,
  ActionsMenuWithSnippetInSharedFolderOwnedByOther,
  ActionsMenuWithSnippetInSharedFolderOwnedBySelf,
  ActionsMenuWithSnippetInSystemSharedFolder,
  ActionsMenuWithSnippetMissingGlobalId,
} from "./ActionsMenu.story";

/*
 * DOM/role/state based tests: opening the menu, asserting which items appear
 * and whether they are enabled/disabled based on the props/selection, plus a
 * share flow. These run in jsdom.
 *
 * Network is mocked via the `@/common/axios` instance that every hook in the
 * tree uses (useWhoAmI, useDeploymentProperty, useCollabora, useOfficeOnline,
 * useShare, useGroups, useUserDetails, useFolders, useDocuments).
 */

const mockAxios = new MockAdapter(axios);

// a plain object, so clearing mocks cannot reset the count
const imageEditorModule = vi.hoisted(() => ({ loads: 0 }));
vi.mock("../../../components/ImageEditingDialog", () => {
  imageEditorModule.loads++;
  return {
    default: ({
      open,
      submitButtonLabel,
      submitHandler,
    }: {
      open: boolean;
      submitButtonLabel?: string;
      submitHandler: (blob: Blob) => void;
    }) =>
      open ? (
        <div role="dialog" aria-label="image editor">
          <button type="button" onClick={() => submitHandler(new Blob(["edited"], { type: "image/png" }))}>
            {submitButtonLabel}
          </button>
        </div>
      ) : null,
  };
});

const whoAmIResponse = {
  id: 1,
  username: "testuser",
  email: "test@example.com",
  firstName: "Test",
  lastName: "User",
  hasPiRole: false,
  hasSysAdminRole: false,
  workbenchId: 1,
};

function stubCommonEndpoints({
  netfilestoresEnabled = false,
  metadataSidecarFileEnabled = false,
}: {
  netfilestoresEnabled?: boolean;
  metadataSidecarFileEnabled?: boolean;
} = {}) {
  // Bootstrap calls made on mount by the component tree.
  mockAxios.onGet("/collaboraOnline/supportedExts").reply(200, {});
  mockAxios.onGet("/officeOnline/supportedExts").reply(200, {});
  // useDeploymentProperty sends the property name as a request param, so we
  // inspect config.params to vary the boolean response per property.
  mockAxios.onGet("/deploymentproperties/ajax/property").reply((config) => {
    const params = config.params as URLSearchParams | undefined;
    const name = params?.get?.("name");
    if (name === "netfilestores.enabled") return [200, netfilestoresEnabled];
    if (name === "gallery.actions.metadata.sidecarFile.enabled") return [200, metadataSidecarFileEnabled];
    return [200, false];
  });

  // MoveDialog (rendered in the tree) loads the gallery listing on mount.
  mockAxios.onGet(/\/gallery\/getUploadedFiles.*/).reply(200, {
    data: { parentId: 1, items: { results: [] } },
  });
  // Filestores endpoint hit when the netfile (iRODS/S3) actions are shown.
  mockAxios.onGet(/\/filestores.*/).reply(200, []);

  mockAxios.onGet("/api/v1/userDetails/whoami").reply(200, whoAmIResponse);

  // Share dialog data sources.
  mockAxios.onGet("/api/v1/share/document/3").reply(200, {
    sharedDocId: 3,
    sharedDocName: "My Snippet",
    directShares: [],
    notebookShares: [],
  });
  mockAxios.onGet("/api/v1/share/document/5").reply(200, {
    sharedDocId: 5,
    sharedDocName: "My Second Snippet",
    directShares: [],
    notebookShares: [],
  });
  mockAxios.onGet("/api/v1/groups").reply(200, [
    {
      id: 1,
      globalId: "GP1",
      name: "Alice and Bob's Group",
      type: "LAB_GROUP",
      sharedFolderId: 1,
      sharedSnippetFolderId: 2,
      members: [
        { id: 1, username: "alice", role: "PI" },
        { id: 2, username: "bob", role: "USER" },
      ],
      uniqueName: "aliceAndBobGroup",
      _links: [],
    },
  ]);
  mockAxios.onGet("/api/v1/userDetails/groupMembers").reply(200, [
    {
      id: 2,
      username: "bob",
      email: "bob@example.com",
      firstName: "Bob",
      lastName: "",
      homeFolderId: 2,
      workbenchId: 1,
      hasPiRole: false,
      hasSysAdminRole: false,
      _links: [],
    },
  ]);
  mockAxios.onGet(/\/api\/v1\/folders\/.*/).reply(200, {
    id: 1,
    globalId: "FL1",
    name: "alice-bob",
    created: "2025-09-09T12:05:14.109Z",
    lastModified: "2025-09-09T12:05:14.109Z",
    parentFolderId: 124,
    notebook: false,
    mediaType: null,
    pathToRootFolder: [],
    _links: [],
  });

  mockAxios.onPost("/api/v1/share").reply(200, {
    shareInfos: [],
    failedShares: [],
    _links: [],
  });
  mockAxios.onPut("/api/v1/share").reply(200, {
    shareInfo: {
      id: 1,
      sharedItemId: 3,
      shareItemName: "My Snippet",
      sharedTargetType: "USER",
      permission: "READ",
      _links: [],
    },
    _links: [],
  });
  mockAxios.onDelete(/\/api\/v1\/share\/.*/).reply(204);

  // SidecarFile preview (registered before the catch-all so it wins).
  mockAxios.onPost(/\/sidecarFile\/preview$/).reply(200, {
    filename: "folder.sidecar.yaml",
    content: "schemaVersion: ltds-datacite4.3",
  });

  // Catch-all so any other bootstrap request resolves cleanly rather than
  // 404-ing and surfacing an error alert that would pollute role="alert".
  mockAxios.onAny().reply(200, {});
}

beforeEach(() => {
  mockAxios.reset();
  stubCommonEndpoints();
  server.use(oauthTokenHandler(), raidIntegrationInfoHandler(), emptyShareListingHandler());
});

afterEach(() => {
  cleanup();
  mockAxios.reset();
});

async function openMenu(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("button", { name: "gallery:actionsMenu.actions" }));
}

/*
 * MUI renders disabled menu items as `<li role="menuitem" aria-disabled>`.
 * jest-dom's `toBeDisabled()`/`toBeEnabled()` only recognise the native
 * `disabled` attribute on form controls, not `aria-disabled` on a list item
 * (Playwright's matchers did honour aria-disabled), so we assert the attribute
 * directly to preserve the spec's intent.
 */
function expectMenuItemDisabled(item: HTMLElement) {
  expect(item).toHaveAttribute("aria-disabled", "true");
}
function expectMenuItemEnabled(item: HTMLElement) {
  expect(item).not.toHaveAttribute("aria-disabled", "true");
}

describe("ActionsMenu", () => {
  describe("Should have no axe violations", () => {
    test("Should have no axe violations", async () => {
      const { baseElement } = render(<ActionsMenuWithNonFolder />);
      // Wait for the bootstrap state to settle so the rendered tree is stable.
      await screen.findByRole("button", { name: "gallery:actionsMenu.actions" });
      await expectAccessible(baseElement);
    });
  });

  describe("File menu options", () => {
    test("When the selected file isn't a folder, open should not be visible", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithNonFolder />);
      await openMenu(user);
      await screen.findByRole("menu", { name: "gallery:actionsMenu.label" });
      expect(screen.queryByRole("menuitem", { name: "common:actions.open" })).not.toBeInTheDocument();
    });

    test("When the selected file is a folder, open should be visible", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithFolder />);
      await openMenu(user);
      expect(await screen.findByRole("menuitem", { name: "common:actions.open" })).toBeVisible();
    });

    test("When the selected file is a snippet, download should be disabled", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippet />);
      await openMenu(user);
      expectMenuItemDisabled(await screen.findByRole("menuitem", { name: /common:actions\.download/i }));
    });

    /* the dialog is a React child of the Menu, which closes on Tab and so used to unmount it */
    test("Tab inside the version history dialog moves focus rather than closing it", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithNonFolder />);
      await openMenu(user);
      await user.click(await screen.findByRole("menuitem", { name: /gallery:actionsMenu\.versionHistory\.menuItem/i }));
      const dialog = await screen.findByRole("dialog");
      await user.tab();
      expect(dialog).toBeInTheDocument();
    });

    /* the Tab fix stops propagation, so this pins that dismissal still works */
    test("Escape still closes the version history dialog", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithNonFolder />);
      await openMenu(user);
      await user.click(await screen.findByRole("menuitem", { name: /gallery:actionsMenu\.versionHistory\.menuItem/i }));
      await screen.findByRole("dialog");
      await user.keyboard("{Escape}");
      await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    });

    test("When the selected file is a snippet, view version history should be disabled", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippet />);
      await openMenu(user);
      expectMenuItemDisabled(
        await screen.findByRole("menuitem", { name: /gallery:actionsMenu\.versionHistory\.menuItem/i }),
      );
    });

    test("Share should always be visible and enabled when only snippets are selected", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippet />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: "common:actions.share" });
      expect(share).toBeVisible();
      await waitFor(() => expectMenuItemEnabled(share));
    });

    test("Share should be disabled when snippets and non-snippets are selected together", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithMixedSelection />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: /common:actions\.share/i });
      expect(share).toBeVisible();
      expectMenuItemDisabled(share);
    });

    test("Share should open dialog for a single snippet", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippet />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: "common:actions.share" });
      await waitFor(() => expectMenuItemEnabled(share));
      await user.click(share);
      expect(await screen.findByRole("dialog", { name: "common:shareDialog.titleSingle" })).toBeVisible();
    });

    test("Share should pass all selected snippets to the dialog", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithMultipleSnippets />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: "common:actions.share" });
      await waitFor(() => expectMenuItemEnabled(share));
      await user.click(share);
      expect(await screen.findByRole("dialog", { name: "common:shareDialog.titleMultiple" })).toBeVisible();

      // Share info should be requested for both selected snippets.
      await waitFor(() => {
        const requestedPaths = mockAxios.history.get.map((req) => req.url);
        expect(requestedPaths).toContain("/api/v1/share/document/3");
        expect(requestedPaths).toContain("/api/v1/share/document/5");
      });
    });

    test("Share should be disabled when snippet global ID is missing", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippetMissingGlobalId />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: /common:actions\.share/i });
      await waitFor(() => expectMenuItemDisabled(share));
      expect(share).toMatchTextContent("gallery:actionsMenu.validation.missingGlobalId");
    });

    test("Share should be enabled when the current user owns a snippet in a shared folder", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippetInSharedFolderOwnedBySelf />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: "common:actions.share" });
      expect(share).toBeVisible();
      await waitFor(() => expectMenuItemEnabled(share));
    });

    test("Share should be disabled when another user owns a snippet in a shared folder", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippetInSharedFolderOwnedByOther />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: /common:actions\.share/i });
      expect(share).toBeVisible();
      await waitFor(() => expectMenuItemDisabled(share));
      expect(share).toMatchTextContent("gallery:actionsMenu.validation.onlyOwnerCanShare");
    });

    test("Share should not be enabled for a snippet in a system shared folder", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippetInSystemSharedFolder />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: /common:actions\.share/i });
      expect(share).toBeVisible();
      await waitFor(() => expectMenuItemDisabled(share));
      expect(share).toMatchTextContent("gallery:actionsMenu.validation.onlyOwnerCanShare");
    });

    test("Share should be disabled while the current user details are still loading", async () => {
      // Never resolve whoami so the hook stays in the "loading" state.
      mockAxios.onGet("/api/v1/userDetails/whoami").reply(
        () =>
          new Promise(() => {
            /* intentionally never resolves */
          }),
      );

      const user = userEvent.setup();
      render(<ActionsMenuWithSnippet />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: /common:actions\.share/i });
      expect(share).toBeVisible();
      expectMenuItemDisabled(share);
      expect(share).toMatchTextContent("gallery:actionsMenu.validation.loadingUser");
    });

    test("Saving a gallery share should show success alert and close dialog", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithSnippet />);
      await openMenu(user);
      const share = await screen.findByRole("menuitem", { name: "common:actions.share" });
      await waitFor(() => expectMenuItemEnabled(share));
      await user.click(share);

      const dialog = await screen.findByRole("dialog", {
        name: "common:shareDialog.titleSingle",
      });

      // Select Bob from the recipient dropdown.
      const recipientDropdown = within(dialog).getByRole("combobox", {
        name: "common:shareDialog.autocomplete.label",
      });
      await user.click(recipientDropdown);
      const bobOption = await screen.findByRole("option", { name: /^Bob/ });
      await user.click(bobOption);

      // Once a recipient is added the action button changes to "Save".
      const saveButton = await within(dialog).findByRole("button", {
        name: "common:actions.save",
      });
      await user.click(saveButton);

      // Success alert appears...
      expect(await screen.findByRole("alert", undefined, { timeout: 5000 })).toMatchTextContent(
        "common:shareDialog.updatedSuccessfully",
      );

      // ...and the share dialog closes.
      await waitFor(() => {
        expect(screen.queryByRole("dialog", { name: "common:shareDialog.titleSingle" })).not.toBeInTheDocument();
      });
    });
  });

  describe("View", () => {
    test("an image that cannot be opened says why", async () => {
      const reason =
        "This item cannot be opened: version 0.7.0 of the iRODS HTTP API cannot reach a file or folder with a + in its name or path.";
      const user = userEvent.setup();
      render(<ActionsMenuWithImageThatCannotBeOpened reason={reason} />);

      await openMenu(user);
      await user.click(screen.getByRole("menuitem", { name: /gallery:actionsMenu.view/ }));

      expect(await screen.findByText(reason)).toBeInTheDocument();
    });
  });

  describe("S3 menu item", () => {
    test("Opening the actions menu for an S3-capable file should not produce MUI styling errors", async () => {
      mockAxios.reset();
      stubCommonEndpoints({ netfilestoresEnabled: true });

      const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});

      try {
        const user = userEvent.setup();
        render(<ActionsMenuWithNonFolder />);
        await openMenu(user);
        expect(await screen.findByRole("menuitem", { name: "gallery:actionsMenu.moveToS3" })).toBeVisible();

        const errorMessages = errorSpy.mock.calls.map((args) => args.map((a) => String(a)).join(" "));
        const muiErrors = errorMessages.filter((msg) => /MUI.*Unsupported|MUI error #9/i.test(msg));
        expect(muiErrors).toHaveLength(0);
        expect(errorMessages).toEqual([]);
      } finally {
        errorSpy.mockRestore();
      }
    });

    test("Move to iRODS and Move to S3 should be hidden when netfilestores is disabled", async () => {
      const user = userEvent.setup();
      render(<ActionsMenuWithNonFolder />);
      await openMenu(user);
      await screen.findByRole("menu", { name: "gallery:actionsMenu.label" });
      expect(screen.queryByRole("menuitem", { name: "gallery:actionsMenu.moveToIrods" })).not.toBeInTheDocument();
      expect(screen.queryByRole("menuitem", { name: "gallery:actionsMenu.moveToS3" })).not.toBeInTheDocument();
    });
  });

  describe("Generate Data Record action", () => {
    test("is hidden when gallery.actions.metadata.sidecarFile.enabled is false", async () => {
      // A selection is present so the menu opens even with the property off.
      const user = userEvent.setup();
      render(<ActionsMenuWithFolder />);
      await openMenu(user);
      await screen.findByRole("menu", { name: "gallery:actionsMenu.label" });
      expect(
        screen.queryByRole("menuitem", { name: /gallery:actionsMenu\.generateDataRecord/i }),
      ).not.toBeInTheDocument();
    });

    test("is shown but disabled when enabled and not in an S3 filestore", async () => {
      mockAxios.reset();
      stubCommonEndpoints({ metadataSidecarFileEnabled: true });
      const user = userEvent.setup();
      render(<ActionsMenuWithFolder />);
      await openMenu(user);
      const item = await screen.findByRole("menuitem", {
        name: /gallery:actionsMenu\.generateDataRecord/i,
      });
      await waitFor(() => expectMenuItemDisabled(item));
    });

    test("opens with no selection and is enabled inside a writable S3 filestore", async () => {
      mockAxios.reset();
      stubCommonEndpoints({ metadataSidecarFileEnabled: true });
      const user = userEvent.setup();
      render(<ActionsMenuInWritableS3Filestore />);
      // The no-selection open depends on the async deployment-property fetch, so wait for
      // the Actions button to become enabled before opening it.
      await waitFor(() => expect(screen.getByRole("button", { name: "gallery:actionsMenu.actions" })).toBeEnabled());
      await openMenu(user);
      const item = await screen.findByRole("menuitem", {
        name: /gallery:actionsMenu\.generateDataRecord/i,
      });
      await waitFor(() => expectMenuItemEnabled(item));
    });

    test("other actions stay disabled when the menu opens with no selection in a writable S3 filestore", async () => {
      // Generate Data Record is the only action that works without a selection; the
      // rest must not become clickable just because the menu can now open empty.
      mockAxios.reset();
      stubCommonEndpoints({ metadataSidecarFileEnabled: true });
      const user = userEvent.setup();
      render(<ActionsMenuInWritableS3Filestore />);
      await waitFor(() => expect(screen.getByRole("button", { name: "gallery:actionsMenu.actions" })).toBeEnabled());
      await openMenu(user);
      await waitFor(() =>
        expectMenuItemEnabled(screen.getByRole("menuitem", { name: /gallery:actionsMenu\.generateDataRecord/i })),
      );
      for (const name of [
        /common:actions\.duplicate/i,
        /common:actions\.move/i,
        /common:actions\.download/i,
        /common:actions\.export/i,
        /common:actions\.delete/i,
      ]) {
        expectMenuItemDisabled(screen.getByRole("menuitem", { name }));
      }
      // view/edit must report "nothing selected", not "too many items selected", when empty.
      for (const name of [/common:actions\.edit/i, /gallery:actionsMenu\.view/i]) {
        const item = screen.getByRole("menuitem", { name });
        expectMenuItemDisabled(item);
        expect(item).toMatchTextContent(/gallery:actionsMenu\.validation\.nothingSelected/);
        expect(item).not.toMatchTextContent(/gallery:actionsMenu\.validation\.tooManyItems/);
      }
    });

    test("clicking Generate Data Record opens the sidecar preview dialog", async () => {
      mockAxios.reset();
      stubCommonEndpoints({ metadataSidecarFileEnabled: true });
      const user = userEvent.setup();
      render(<ActionsMenuInWritableS3Filestore />);
      await waitFor(() => expect(screen.getByRole("button", { name: "gallery:actionsMenu.actions" })).toBeEnabled());
      await openMenu(user);
      const item = await screen.findByRole("menuitem", {
        name: /gallery:actionsMenu\.generateDataRecord/i,
      });
      await waitFor(() => expectMenuItemEnabled(item));
      await user.click(item);
      expect(await screen.findByRole("dialog", { name: /gallery:actionsMenu\.generateDataRecord/i })).toBeVisible();
    });

    test("Actions button stays disabled with no selection outside an S3 filestore", async () => {
      // The no-selection open is scoped to writable S3 + the property; elsewhere the
      // Actions button keeps its existing selection requirement.
      mockAxios.reset();
      stubCommonEndpoints({ metadataSidecarFileEnabled: true });
      render(<ActionsMenuWithNoSelection />);
      expect(await screen.findByRole("button", { name: "gallery:actionsMenu.actions" })).toBeDisabled();
    });
  });

  describe("Image editor", () => {
    // one test, because the module-load counter lasts for the whole file
    test("loads the image editor only when Edit is clicked, and saves the image that was opened", async () => {
      mockAxios.reset();
      mockAxios.onGet(/image\.png/).reply(200, new Blob(["image"], { type: "image/png" }));
      let uploadedName: string | undefined;
      mockAxios.onPost("/api/v1/files/").reply((config) => {
        uploadedName = ((config.data as FormData).get("file") as File).name;
        return [200, {}];
      });
      stubCommonEndpoints();
      const user = userEvent.setup();
      render(<ActionsMenuWithEditableImageAndOtherImage />);
      await openMenu(user);
      const editItem = await screen.findByRole("menuitem", { name: /common:actions\.edit/ });
      expect(imageEditorModule.loads).toBe(0);
      await user.click(editItem);
      expect(await screen.findByRole("dialog", { name: "image editor" })).toHaveTextContent(
        "gallery:actionsMenu.saveAsNewImage",
      );
      expect(imageEditorModule.loads).toBe(1);

      await user.click(screen.getByRole("button", { name: "Select other image" }));
      await user.click(screen.getByRole("button", { name: "gallery:actionsMenu.saveAsNewImage" }));
      await waitFor(() => expect(uploadedName).toBe("Foo_edited"));
    });
  });
});
