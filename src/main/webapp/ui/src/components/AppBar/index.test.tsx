import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/useWhoAmI";
import "@/__tests__/__mocks__/useWebSocketNotifications";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { I18nextProvider } from "react-i18next";
import { stubAppChrome, uiNavigationData, type VisibleTabs } from "@/__tests__/helpers/appChrome";
import { createTestI18n } from "@/__tests__/helpers/createTestI18n";
import axios from "@/common/axios";
import useWebSocketNotifications from "@/hooks/websockets/useWebSocketNotifications";
import common from "@/modules/common/i18n/locales/en-US/common.json";
import { SimplePageWithAppBar } from "./index.story";

const mockAxios = new MockAdapter(axios);

function stubEndpoints(visibleTabs?: Partial<VisibleTabs>, updateBannerVersion?: string) {
  mockAxios.reset();
  stubAppChrome(mockAxios, { visibleTabs, updateBannerVersion });
  // Any other request the bootstrap fires (e.g. whoami when not mocked) should
  // resolve cleanly rather than reject and produce console noise.
  mockAxios.onAny().reply(200, {});
}

/**
 * The avatar button is disabled while the nav data is loading, so wait for the
 * enabled (loaded) state before interacting with the account menu.
 */
async function waitForLoaded() {
  await waitFor(() => {
    expect(screen.getByRole("button", { name: "common:appBar.accountMenuAccessible" })).toBeEnabled();
  });
}

describe("App Bar", () => {
  beforeEach(() => {
    stubEndpoints();
  });

  afterEach(() => {
    mockAxios.reset();
  });

  describe("Hidden heading", () => {
    /*
     * The app bar should have a visually hidden heading that is accessible to
     * screen readers when we don't show the heading to all users.
     */
    test("On Workspace, a hidden heading should be shown", async () => {
      render(<SimplePageWithAppBar variant="page" currentPage="workspace" />);
      const heading = await screen.findByRole("heading", { level: 1 });
      expect(heading).toHaveTextContent("common:appBar.sections.workspace.title");
    });

    test("On Inventory, a hidden heading should be shown", async () => {
      render(<SimplePageWithAppBar variant="page" currentPage="inventory" />);
      const heading = await screen.findByRole("heading", { level: 1 });
      expect(heading).toHaveTextContent("common:appBar.sections.inventory.title");
    });

    test("On Gallery, a hidden heading should be shown", async () => {
      render(<SimplePageWithAppBar variant="page" currentPage="gallery" />);
      const heading = await screen.findByRole("heading", { level: 1 });
      expect(heading).toHaveTextContent("common:appBar.sections.gallery.title");
    });

    test("On System, a hidden heading should be shown", async () => {
      render(<SimplePageWithAppBar variant="page" currentPage="system" />);
      const heading = await screen.findByRole("heading", { level: 1 });
      expect(heading).toHaveTextContent("common:appBar.sections.system.title");
    });

    test("On My RSpace, a hidden heading should be shown", async () => {
      render(<SimplePageWithAppBar variant="page" currentPage="myRSpace" />);
      const heading = await screen.findByRole("heading", { level: 1 });
      expect(heading).toHaveTextContent("common:appBar.sections.myRSpace.title");
    });

    test("On any other page, a hidden heading should not be shown", async () => {
      render(<SimplePageWithAppBar variant="page" currentPage="Test Page" />);
      await waitForLoaded();
      expect(screen.queryByRole("heading", { level: 1 })).toBe(null);
      /*
       * The app bar should have a visually hidden heading that is accessible to
       * screen readers when we don't show the heading to all users.
       */
    });
  });

  describe("Notification badge", () => {
    const hook = vi.mocked(useWebSocketNotifications);

    afterEach(() => {
      hook.mockReset();
    });

    test("Counts notifications and messages but not special messages", async () => {
      hook.mockReturnValue({
        notificationCount: 2,
        messageCount: 1,
        specialMessageCount: 1,
        connectionStatus: "connected",
      });
      render(<SimplePageWithAppBar variant="page" currentPage="Test Page" />);
      const counter = await screen.findByRole("status", { name: "common:appBar.notificationsAndMessages" });
      expect(counter).toHaveTextContent("3");
      expect(counter).not.toHaveTextContent("4");
    });
  });

  test("On dialog variant, the heading is always shown", async () => {
    render(<SimplePageWithAppBar variant="dialog" currentPage="Test Page" />);
    const heading = await screen.findByRole("heading", { level: 2 });
    expect(heading).toHaveTextContent("Test Page");
  });

  test("account name includes the visible initials and the user's full name", async () => {
    const i18n = await createTestI18n({ common }, "common");
    render(
      <I18nextProvider i18n={i18n}>
        <SimplePageWithAppBar variant="page" />
      </I18nextProvider>,
    );
    const account = await screen.findByRole("button", { name: "Account Menu user user (UU)" });
    expect(account).toHaveTextContent("UU");
  });

  test("account name omits the initial when the avatar shows a profile photo", async () => {
    const body = uiNavigationData();
    mockAxios.reset();
    stubAppChrome(mockAxios);
    // replaces the handler stubAppChrome registered for the same URL
    mockAxios.onGet("/api/v1/userDetails/uiNavigationData").reply(200, {
      ...body,
      userDetails: { ...body.userDetails, profileImgSrc: "/public/profile" },
    });
    mockAxios.onAny().reply(200, {});
    const i18n = await createTestI18n({ common }, "common");
    render(
      <I18nextProvider i18n={i18n}>
        <SimplePageWithAppBar variant="page" />
      </I18nextProvider>,
    );
    expect(await screen.findByRole("button", { name: "Account Menu user user" })).toBeInTheDocument();
  });

  test("account name includes the initial again when the profile photo fails to load", async () => {
    // every image fails, including the detached one MUI's Avatar probes with before rendering <img>
    vi.stubGlobal(
      "Image",
      class {
        onerror: (() => void) | null = null;
        set src(_: string) {
          setTimeout(() => this.onerror?.());
        }
      },
    );
    try {
      const body = uiNavigationData();
      mockAxios.reset();
      stubAppChrome(mockAxios);
      mockAxios.onGet("/api/v1/userDetails/uiNavigationData").reply(200, {
        ...body,
        userDetails: { ...body.userDetails, profileImgSrc: "/public/missing" },
      });
      mockAxios.onAny().reply(200, {});
      const i18n = await createTestI18n({ common }, "common");
      render(
        <I18nextProvider i18n={i18n}>
          <SimplePageWithAppBar variant="page" />
        </I18nextProvider>,
      );
      const account = await screen.findByRole("button", { name: "Account Menu user user (UU)" });
      expect(account).toHaveTextContent("UU");
    } finally {
      vi.unstubAllGlobals();
    }
  });

  test("the account menu retries a profile photo that failed to load earlier", async () => {
    const user = userEvent.setup();
    let failing = true;
    vi.stubGlobal(
      "Image",
      class {
        onerror: (() => void) | null = null;
        onload: (() => void) | null = null;
        set src(_: string) {
          setTimeout(() => (failing ? this.onerror?.() : this.onload?.()));
        }
      },
    );
    try {
      const body = uiNavigationData();
      mockAxios.reset();
      stubAppChrome(mockAxios);
      mockAxios.onGet("/api/v1/userDetails/uiNavigationData").reply(200, {
        ...body,
        userDetails: { ...body.userDetails, profileImgSrc: "/public/flaky" },
      });
      mockAxios.onAny().reply(200, {});
      const i18n = await createTestI18n({ common }, "common");
      render(
        <I18nextProvider i18n={i18n}>
          <SimplePageWithAppBar variant="page" />
        </I18nextProvider>,
      );
      const account = await screen.findByRole("button", { name: "Account Menu user user (UU)" });

      failing = false;
      await user.click(account);

      const menu = await screen.findByRole("menu");
      await waitFor(() => expect(menu.querySelector('img[src="/public/flaky"]')).toBeInTheDocument());
    } finally {
      vi.unstubAllGlobals();
    }
  });

  test("Booking is not a main AppBar link", async () => {
    render(<SimplePageWithAppBar variant="page" />);
    await waitForLoaded();

    expect(screen.queryByRole("link", { name: "common:appBar.sections.booking.title" })).not.toBeInTheDocument();
  });

  test("When the user avatar is clicked, a menu should appear with profile and logout options", async () => {
    const user = userEvent.setup();
    render(<SimplePageWithAppBar variant="page" currentPage="Test Page" />);
    await waitForLoaded();

    await user.click(screen.getByRole("button", { name: "common:appBar.accountMenuAccessible" }));

    const accountMenu = await screen.findByRole("menu", {
      name: "common:appBar.accountMenuAccessible",
    });
    expect(accountMenu).toMatchTextContent("user user");
    const logoutOption = await screen.findByRole("menuitem", {
      name: "common:appBar.logOut",
    });
    expect(logoutOption).toBeVisible();
  });

  describe("Update banner", () => {
    const CLOSE_BANNER = "common:appBar.updateBanner.close";

    test("Shows when the server sends a version", async () => {
      stubEndpoints({}, "v2.30.0");
      render(<SimplePageWithAppBar variant="page" />);

      expect(await screen.findByRole("button", { name: CLOSE_BANNER })).toBeVisible();
    });

    test("Inventory shows no banner", async () => {
      stubEndpoints({}, "v2.30.0");
      render(<SimplePageWithAppBar variant="page" currentPage="inventory" />);
      await waitForLoaded();

      expect(screen.queryByRole("button", { name: CLOSE_BANNER })).not.toBeInTheDocument();
    });
  });

  /*
   * The /uiNavigationData endpoint provides the visibleTabs object, which
   * determines which navigation opions are available in the app bar and the
   * behaviour of the ones that are visible. These options are determined based
   * on the user's permissions and the server configuration.
   */
  describe("visibleTabs", () => {
    test("When visibleTabs.inventory is false, the link should be hidden", async () => {
      stubEndpoints({
        inventory: false,
        myLabGroups: true,
        published: false,
        system: false,
      });
      render(<SimplePageWithAppBar variant="page" />);
      await waitForLoaded();
      expect(screen.queryByRole("link", { name: "common:appBar.sections.inventory.title" })).toBe(null);
      /*
       * This is when the sysadmin has disallowed Inventory entirely.
       */
    });

    test("When visibleTabs.myLabGroups is true, the link should point to /groups/viewPIGroup", async () => {
      stubEndpoints({
        inventory: false,
        myLabGroups: true,
        published: false,
        system: false,
      });
      render(<SimplePageWithAppBar variant="page" />);
      await waitForLoaded();
      const myRSpaceLink = await screen.findByRole("link", {
        name: "common:appBar.sections.myRSpace.title",
      });
      expect(myRSpaceLink.getAttribute("href")).toBe("/groups/viewPIGroup");
      /*
       * For PIs, the MyRSpace link points to the group page for which the user
       * is the PI, which is more helpful to them than their personal page.
       */
    });

    test("When visibleTabs.myLabGroups is false, the link should point to /userform", async () => {
      stubEndpoints({
        inventory: false,
        myLabGroups: false,
        published: false,
        system: false,
      });
      render(<SimplePageWithAppBar variant="page" />);
      await waitForLoaded();
      const myRSpaceLink = await screen.findByRole("link", {
        name: "common:appBar.sections.myRSpace.title",
      });
      expect(myRSpaceLink.getAttribute("href")).toBe("/userform");
      /*
       * For non-PIs, the MyRSpace link points to their account page, which is
       * more helpful to them than the group page.
       */
    });

    test("When visibleTabs.system is false, the link should be hidden", async () => {
      stubEndpoints({
        inventory: false,
        myLabGroups: true,
        published: false,
        system: false,
      });
      render(<SimplePageWithAppBar variant="page" />);
      await waitForLoaded();
      expect(screen.queryByRole("link", { name: "common:appBar.sections.system.title" })).toBe(null);
      /*
       * The System page is only available to sysadmins, so if the user does not
       * have the permissions to view it, it should not be shown.
       */
    });

    test("When visibleTabs.published is false, the menuitem should be hidden", async () => {
      const user = userEvent.setup();
      stubEndpoints({
        inventory: false,
        myLabGroups: true,
        published: false,
        system: false,
      });
      render(<SimplePageWithAppBar variant="page" />);
      await waitForLoaded();
      await user.click(screen.getByRole("button", { name: "common:appBar.accountMenuAccessible" }));
      await screen.findByRole("menu", { name: "common:appBar.accountMenuAccessible" });
      expect(screen.queryByRole("menuitem", { name: "common:appBar.published" })).toBe(null);
      /*
       * The published page is another piece of functionality that the sysadmin
       * can disable for all users, so if it has not been enabled then the
       * menuitem should not be shown.
       */
    });

    test("When published documents are opened, the new tab cannot access this page", async () => {
      const user = userEvent.setup();
      const open = vi.spyOn(window, "open").mockImplementation(() => null);
      stubEndpoints({ published: true });
      render(<SimplePageWithAppBar variant="page" />);
      await waitForLoaded();
      await user.click(screen.getByRole("button", { name: "common:appBar.accountMenuAccessible" }));

      await user.click(await screen.findByRole("menuitem", { name: "common:appBar.published" }));

      expect(open).toHaveBeenCalledWith("/public/publishedView/publishedDocuments", "_blank", "noopener,noreferrer");
    });
  });

  test("On page variant, the icons on the right should be in the correct order", async () => {
    render(<SimplePageWithAppBar variant="page" accessibilityTips={{ supportsHighContrastMode: true }} />);
    await waitForLoaded();

    const accountMenuButton = screen.getByRole("button", {
      name: "common:appBar.accountMenuAccessible",
    });
    expect(accountMenuButton).toBeVisible();
    const helpMenuButton = screen.getByRole("button", { name: "common:helpDocs.openHelp" });
    expect(helpMenuButton).toBeVisible();

    const accountBeforeHelp = Boolean(
      accountMenuButton.compareDocumentPosition(helpMenuButton) & Node.DOCUMENT_POSITION_FOLLOWING,
    );
    expect(accountBeforeHelp, "Account button should be before Help button").toBe(true);
    /*
     * This is so that across the different variants the help button remains in a
     * consistent location -- the furthest right -- as having help be in a
     * consistent location across the entire product is an a11y requirement.
     */
  });

  test("On dialog variant, the icons on the right should be in the correct order", async () => {
    render(<SimplePageWithAppBar variant="dialog" accessibilityTips={{ supportsHighContrastMode: true }} />);

    const accessibilityTipsButton = await screen.findByRole("button", {
      name: "common:accessibilityTips.buttonLabel",
    });
    expect(accessibilityTipsButton).toBeVisible();
    const helpMenuButton = screen.getByRole("button", { name: "common:helpDocs.openHelp" });
    expect(helpMenuButton).toBeVisible();

    const accessibilityTipsBeforeHelp = Boolean(
      accessibilityTipsButton.compareDocumentPosition(helpMenuButton) & Node.DOCUMENT_POSITION_FOLLOWING,
    );
    expect(accessibilityTipsBeforeHelp, "Accessibility Tips button should be before Help button").toBe(true);
    /*
     * This is so that across the different variants the help button remains in a
     * consistent location -- the furthest right -- as having help be in a
     * consistent location across the entire product is an a11y requirement.
     */
  });
});
