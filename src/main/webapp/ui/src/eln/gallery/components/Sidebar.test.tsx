import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/matchMedia";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { expectAccessible } from "@/__tests__/accessibility";
import axios from "@/common/axios";
import allIntegrationsAreDisabled from "../../apps/__tests__/allIntegrationsAreDisabled.json";
import {
  DefaultSidebar,
  FilestoresOnlySidebar,
  FilestoresSectionSidebar,
  queryClient,
  S3_FILESTORE_ID,
  S3FilestoreSidebar,
} from "./Sidebar.story";

const mockAxios = new MockAdapter(axios);

/**
 * Mirror the network stubs the Playwright spec installed via `router.route`,
 * for the endpoints the Sidebar (and its providers) hit on mount. All of these
 * calls go through `@/common/axios`, so they are mocked via MockAdapter rather
 * than the global fetch mock.
 */
function mockNetwork() {
  // Analytics provider
  mockAxios.onGet("/public/analyticsProperties").reply(200, { analyticsEnabled: false });

  // UiPreferences provider
  mockAxios.onGet("/userform/ajax/preference").reply(200, {});
  mockAxios.onPost("/userform/ajax/preference").reply(200, {});

  // Deployment property lookup (netfilestores.enabled), used by Sidebar +
  // AddFilestoreMenuItem
  mockAxios.onGet("/deploymentproperties/ajax/property").reply(200, false);

  // Folder creation endpoint (galleryApi baseURL is /gallery/ajax)
  mockAxios.onPost("/gallery/ajax/createFolder").reply(200, {
    data: true,
    error: null,
    success: true,
    errorMsg: null,
  });

  // S3 filestore folder creation endpoint
  mockAxios.onPost(`/api/v1/gallery/filestores/${S3_FILESTORE_ID}/folder`).reply(200, {
    data: "my-bucket/test/",
  });

  // DmpMenuSection derives the DMP menu from /allIntegrations
  mockAxios.onGet("/integration/allIntegrations").reply(200, {
    ...allIntegrationsAreDisabled,
    data: {
      ...allIntegrationsAreDisabled.data,
      DMPTOOL: {
        ...allIntegrationsAreDisabled.data.DMPTOOL,
        available: true,
      },
      DMPONLINE: {
        ...allIntegrationsAreDisabled.data.DMPONLINE,
        available: true,
        enabled: true,
      },
    },
  });

  // AddFilestoreMenuItem fetches the configured filesystems on mount.
  mockAxios.onGet("/api/v1/gallery/filesystems").reply(200, [
    {
      id: 1,
      name: "irods test",
      url: "irods-test.researchspace.com",
      clientType: "IRODS",
      authType: "PASSWORD",
      options: {},
      loggedAs: null,
    },
  ]);
}

describe("Sidebar", () => {
  beforeEach(() => {
    mockAxios.reset();
    mockNetwork();
    queryClient.clear();
  });

  afterEach(() => {
    mockAxios.reset();
    vi.clearAllMocks();
  });

  test("Reopening the create menu reuses the cached integration states", async () => {
    const user = userEvent.setup();
    render(<DefaultSidebar />);

    const allIntegrationsCalls = () => mockAxios.history.get.filter((req) => req.url?.includes("allIntegrations"));
    const integrationInfoCalls = () => mockAxios.history.get.filter((req) => req.url?.includes("integrationInfo"));

    await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
    await screen.findByRole("menuitem", { name: /dmpIntegrations.dmponline/ });
    expect(allIntegrationsCalls()).toHaveLength(1);
    expect(integrationInfoCalls()).toHaveLength(0);

    await user.keyboard("{Escape}");
    await waitFor(() => {
      expect(screen.queryByRole("menuitem", { name: /dmpIntegrations.dmponline/ })).not.toBeInTheDocument();
    });

    await user.click(screen.getByRole("button", { name: "common:actions.create" }));
    await screen.findByRole("menuitem", { name: /dmpIntegrations.dmponline/ });
    expect(allIntegrationsCalls()).toHaveLength(1);
    expect(integrationInfoCalls()).toHaveLength(0);
  });

  test("Should have no axe violations", async () => {
    const { baseElement } = render(<DefaultSidebar />);

    // wait for the sidebar to be on screen before scanning
    await screen.findByRole("button", { name: "common:actions.create" });

    await expectAccessible(baseElement);
  });

  describe("Limited to one section", () => {
    test("shows only that section's tab, with no Create button", async () => {
      const user = userEvent.setup();
      const { baseElement } = render(<FilestoresOnlySidebar />);

      const tabs = within(await screen.findByRole("navigation")).getAllByRole("button");
      expect(tabs).toHaveLength(1);
      expect(tabs[0]).toHaveTextContent("gallery:sections.networkFiles");
      // arrow keys must not move the roving tab stop off the only tab
      tabs[0].focus();
      await user.keyboard("{ArrowDown}");
      expect(tabs[0]).toHaveAttribute("tabindex", "0");
      expect(screen.queryByRole("button", { name: "common:actions.create" })).not.toBeInTheDocument();
      await expectAccessible(baseElement);
    });

    test("keeps the Create button and every section without a limit", async () => {
      render(<DefaultSidebar />);

      await screen.findByRole("button", { name: "common:actions.create" });
      // the nine sections other than Filestores, which this deployment has switched off
      expect(within(screen.getByRole("navigation")).getAllByRole("button")).toHaveLength(9);
    });
  });

  describe("Upload Files", () => {
    test("Inside an S3 filestore with direct upload, uploads the chosen files to the filestore", async () => {
      mockAxios.onPost(`/api/v1/gallery/filestores/${S3_FILESTORE_ID}/upload`).reply(201, {});
      // the input's accept="*" is not a pattern user-event understands
      const user = userEvent.setup({ applyAccept: false });
      const { baseElement } = render(<S3FilestoreSidebar directUploadEnabled />);

      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
      const item = await screen.findByRole("menuitem", { name: /gallery:sidebar.uploadFiles/ });
      expect(item).not.toHaveAttribute("aria-disabled", "true");
      const input = baseElement.querySelector<HTMLInputElement>('input[type="file"]');
      if (!input) throw new Error("No file input");
      await user.upload(input, new File(["x"], "data.csv"));

      await waitFor(() => {
        const req = mockAxios.history.post.find((r) => r.url?.includes(`filestores/${S3_FILESTORE_ID}/upload`));
        if (!req) throw new Error("No upload request");
        expect((req.data as FormData).get("path")).toBe("");
      });
      expect(mockAxios.history.post.some((r) => r.baseURL === "/api/v1/files")).toBe(false);
    });

    test("In a Gallery folder, uploads the chosen files into that folder", async () => {
      mockAxios.onPost("/").reply(200, {});
      const user = userEvent.setup({ applyAccept: false });
      const { baseElement } = render(<DefaultSidebar />);

      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
      const item = await screen.findByRole("menuitem", { name: /gallery:sidebar.uploadFiles/ });
      expect(item).not.toHaveAttribute("aria-disabled", "true");
      const input = baseElement.querySelector<HTMLInputElement>('input[type="file"]');
      if (!input) throw new Error("No file input");
      await user.upload(input, new File(["x"], "data.csv"));

      await waitFor(() => {
        const req = mockAxios.history.post.find((r) => r.baseURL === "/api/v1/files");
        if (!req) throw new Error("No Gallery upload request");
        expect((req.data as FormData).get("folderId")).not.toBeNull();
      });
      expect(mockAxios.history.post.some((r) => r.url?.includes("filestores/"))).toBe(false);
    });

    test("Inside an S3 filestore without direct upload, the upload item is disabled", async () => {
      const user = userEvent.setup();
      render(<S3FilestoreSidebar />);

      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
      expect(await screen.findByRole("menuitem", { name: /gallery:sidebar.uploadFiles/ })).toHaveAttribute(
        "aria-disabled",
        "true",
      );
    });

    test("In the Filestores section's list of filestores, the upload item is disabled", async () => {
      const user = userEvent.setup();
      render(<FilestoresSectionSidebar />);

      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
      expect(await screen.findByRole("menuitem", { name: /gallery:sidebar.uploadFiles/ })).toHaveAttribute(
        "aria-disabled",
        "true",
      );
    });

    test("With direct upload but no write access, the upload item is disabled and says why", async () => {
      const user = userEvent.setup();
      render(<S3FilestoreSidebar directUploadEnabled canWrite={false} />);

      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
      const item = await screen.findByRole("menuitem", { name: /gallery:sidebar.uploadFiles/ });
      expect(item).toHaveAttribute("aria-disabled", "true");
      expect(within(item).getByText("gallery:sidebar.noWriteAccess")).toBeVisible();
    });
  });

  describe("New Folder", () => {
    test("Clicking the Submit button should work", async () => {
      const user = userEvent.setup();
      render(<DefaultSidebar />);

      // the sidebar is visible
      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));

      // the user clicks the New Folder menu item
      await user.click(await screen.findByRole("menuitem", { name: "gallery:sidebar.createFolder" }));

      // the New Folder dialog should be visible
      const dialog = await screen.findByRole("dialog");
      expect(dialog).toBeVisible();
      expect(within(dialog).getByRole("heading", { name: "gallery:sidebar.createFolder" })).toBeVisible();

      // the user types a folder name
      await user.type(within(dialog).getByRole("textbox"), "test");

      // the user clicks the Create button in the dialog
      await user.click(within(dialog).getByRole("button", { name: "common:actions.create" }));

      // a folder creation request should be made
      await waitFor(() => {
        expect(mockAxios.history.post.some((req) => req.url?.includes("createFolder"))).toBe(true);
      });

      // submission closes the dialog
      await waitFor(() => {
        expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      });
    });

    test("Inside an S3 filestore, creates the folder via the filestore API", async () => {
      const user = userEvent.setup();
      render(<S3FilestoreSidebar />);

      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));
      await user.click(await screen.findByRole("menuitem", { name: "gallery:sidebar.createFolder" }));

      const dialog = await screen.findByRole("dialog");
      // S3 gets the filestore-specific title and the "no native folders" note
      expect(within(dialog).getByRole("heading", { name: "gallery:sidebar.createFilestoreFolder" })).toBeVisible();
      expect(within(dialog).getByText("gallery:sidebar.s3FolderNote")).toBeVisible();
      await user.type(within(dialog).getByRole("textbox"), "test");
      await user.click(within(dialog).getByRole("button", { name: "common:actions.create" }));

      // the request goes to the filestore folder endpoint, not the local one
      await waitFor(() => {
        const req = mockAxios.history.post.find((r) => r.url?.includes(`filestores/${S3_FILESTORE_ID}/folder`));
        expect(req).toBeDefined();
        expect(JSON.parse(String(req?.data))).toEqual({ path: "", name: "test" });
      });
      expect(mockAxios.history.post.some((r) => r.url?.includes("createFolder"))).toBe(false);

      await waitFor(() => {
        expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      });
    });

    test("Pressing enter to Submit should work", async () => {
      const user = userEvent.setup();
      render(<DefaultSidebar />);

      // the sidebar is visible
      await user.click(await screen.findByRole("button", { name: "common:actions.create" }));

      // the user clicks the New Folder menu item
      await user.click(await screen.findByRole("menuitem", { name: "gallery:sidebar.createFolder" }));

      // the New Folder dialog should be visible
      const dialog = await screen.findByRole("dialog");
      expect(dialog).toBeVisible();
      expect(within(dialog).getByRole("heading", { name: "gallery:sidebar.createFolder" })).toBeVisible();

      // the user types a folder name and presses Enter
      const textbox = within(dialog).getByRole("textbox");
      await user.type(textbox, "test{Enter}");

      // a folder creation request should be made
      await waitFor(() => {
        expect(mockAxios.history.post.some((req) => req.url?.includes("createFolder"))).toBe(true);
      });

      // submission closes the dialog
      await waitFor(() => {
        expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      });
    });
  });
});
