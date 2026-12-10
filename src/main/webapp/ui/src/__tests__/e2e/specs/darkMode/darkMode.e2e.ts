import { expect, type Page } from "@playwright/test";
import type { DocumentsClient } from "@/__tests__/e2e/api/clients/DocumentsClient";
import type { FoldersClient } from "@/__tests__/e2e/api/clients/FoldersClient";
import {
  backgroundLuminance,
  colourContrastViolations,
  darkSwitches,
  expectAmoledMode,
  expectAmoledPage,
  expectDarkMode,
  expectDarkPage,
  expectLightMode,
  expectLightPageWithoutDarkSheets,
  expectPlainDarkMode,
  MODE_COOKIE,
  modeCookie,
  recordDarkSwitches,
  storedDarkScheme,
  storedMode,
  textContrast,
} from "@/__tests__/e2e/assertions/colorMode";
import { storageStatePath } from "@/__tests__/e2e/authState";
import { env } from "@/__tests__/e2e/env";
import { test } from "@/__tests__/e2e/fixtures/colorMode";
import type { NotebookPage } from "@/__tests__/e2e/pageObjects/notebook/NotebookPage";
import type { WorkspacePage } from "@/__tests__/e2e/pageObjects/workspace/WorkspacePage";
import { tags } from "@/__tests__/e2e/tags";
import { uniqueName } from "@/__tests__/e2e/testData";
import { SYSADMIN } from "@/__tests__/e2e/users";

type Setup = {
  page: Page;
  pageWorkspace: WorkspacePage;
  pageNotebook: NotebookPage;
  clientDocuments: DocumentsClient;
  clientFolders: FoldersClient;
};

type PageUnderTest = { name: string; open: (setup: Setup) => Promise<void> };

/** Opens a page and waits for the requests that fill it, so axe sees the finished page. */
function path(name: string, url: string): PageUnderTest {
  return {
    name,
    open: async ({ page }) => {
      await page.goto(url);
      await page.waitForLoadState("networkidle");
    },
  };
}

async function createNotebook({ page, pageNotebook, clientDocuments, clientFolders }: Setup): Promise<void> {
  const notebook = await clientFolders.create({ name: uniqueName("DarkModeNotebook"), notebook: true });
  await clientDocuments.create({
    name: uniqueName("DarkModeEntry"),
    parentFolderId: notebook.id,
    fields: [{ content: "<p>Notebook entry text</p>" }],
  });
  await page.goto(`/notebookEditor/${notebook.id}`);
  await pageNotebook.isLoaded();
  await page.waitForLoadState("networkidle");
}

const USER_PAGES: PageUnderTest[] = [
  path("Workspace", "/workspace"),
  {
    name: "the document editor",
    open: async ({ page, pageWorkspace }) => {
      await pageWorkspace.open();
      await pageWorkspace.createBasicDocument();
      await page.waitForLoadState("networkidle");
    },
  },
  { name: "a notebook", open: createNotebook },
  path("My RSpace", "/groups/viewPIGroup"),
  path("the profile page", "/userform"),
  path("Gallery", "/gallery"),
  path("Inventory", "/inventory"),
  path("Apps", "/apps"),
  path("the form editor", "/workspace/editor/form/"),
  path("the forms list", "/workspace/editor/form/list"),
];

const SYSADMIN_PAGES: PageUnderTest[] = [
  path("the System users page", "/system"),
  path("the System configuration page", "/system/config"),
  path("the System groups page", "/system/groups/list"),
];

const LOGGED_OUT_PAGES: PageUnderTest[] = [
  path("the login page", "/login"),
  path("the signup page", "/signup"),
  path("the password reset page", "/public/requestPasswordReset"),
];

const PLUGIN_TITLE = "Dilution calculator";
const PLUGIN_URL = "/scripts/externalTinymcePlugins/tools/dilution-calculator.html";

function describePages(role: string, pages: PageUnderTest[]): void {
  test.describe("in dark mode", () => {
    test.use({ colorMode: "dark" });
    for (const entry of pages) {
      test(`As ${role}, I see ${entry.name} dark with legible text`, async ({
        page,
        pageErrors,
        pageWorkspace,
        pageNotebook,
        clientDocuments,
        clientFolders,
      }) => {
        await entry.open({ page, pageWorkspace, pageNotebook, clientDocuments, clientFolders });
        await expectDarkPage(page);
        expect(await colourContrastViolations(page)).toEqual([]);
        expect(pageErrors).toEqual([]);
      });
    }
  });

  test.describe("in light mode", () => {
    test.use({ colorMode: "light" });
    for (const entry of pages) {
      test(`As ${role}, I see ${entry.name} light without dark stylesheets`, async ({
        page,
        pageErrors,
        pageWorkspace,
        pageNotebook,
        clientDocuments,
        clientFolders,
      }) => {
        await entry.open({ page, pageWorkspace, pageNotebook, clientDocuments, clientFolders });
        await expectLightPageWithoutDarkSheets(page);
        expect(pageErrors).toEqual([]);
      });
    }
  });
}

test.describe("Dark mode", { tag: tags.DARK_MODE }, () => {
  test.describe("pages as a user", () => {
    describePages("a user", USER_PAGES);
  });

  test.describe("pages as a sysadmin", () => {
    test.use({ storageState: storageStatePath(SYSADMIN.username) });
    describePages("a sysadmin", SYSADMIN_PAGES);
  });

  test.describe("pages when logged out", () => {
    test.use({ storageState: { cookies: [], origins: [] } });
    describePages("a visitor", LOGGED_OUT_PAGES);
  });

  test.describe("switching", () => {
    test.use({ colorMode: "light" });

    test("As a user, I can switch between light, dark and system mode from the account menu, without a reload, and my other tabs follow", async ({
      page,
      pageWorkspace,
      componentColorModeMenu,
      secondTab,
    }) => {
      await pageWorkspace.open();
      await secondTab.page.goto("/gallery");
      await expectLightMode(secondTab.page);
      await page.evaluate(() => {
        (window as unknown as { e2eNotReloaded: boolean }).e2eNotReloaded = true;
      });

      await componentColorModeMenu.choose("dark");
      await expectDarkPage(page);
      await expectDarkPage(secondTab.page);
      expect(await storedMode(page)).toBe("dark");
      expect(await modeCookie(page)).toBe("dark");

      // The browser reports a light system setting, so system mode shows light.
      await componentColorModeMenu.choose("system");
      await expectLightMode(page);
      await expectLightMode(secondTab.page);
      expect(await storedMode(page)).toBe("system");
      expect(await modeCookie(page)).toBe("system");

      // On a dark system, system mode shows dark and stays the checked choice.
      await page.emulateMedia({ colorScheme: "dark" });
      await expectDarkPage(page);
      await componentColorModeMenu.open();
      await expect(componentColorModeMenu.items).toHaveCount(4);
      await expect(componentColorModeMenu.item("system")).toHaveAttribute("aria-checked", "true");
      await expect(componentColorModeMenu.item("dark")).toHaveAttribute("aria-checked", "false");
      await componentColorModeMenu.close();

      expect(await page.evaluate(() => (window as unknown as { e2eNotReloaded?: boolean }).e2eNotReloaded)).toBe(true);
    });

    test("As a user, switching to dark never shows the page dark before its dark stylesheets have loaded", async ({
      page,
      pageWorkspace,
      componentColorModeMenu,
    }) => {
      await recordDarkSwitches(page);
      await pageWorkspace.open();
      await componentColorModeMenu.choose("dark");
      await expectDarkPage(page);
      expect(await darkSwitches(page)).toEqual([{ pendingSheets: [], hidden: false }]);
    });
  });

  test.describe("late legacy stylesheets", () => {
    test.use({ colorMode: "light" });

    test("As a user, dismissing a message fragment leaves the shared dark stylesheets in place", async ({
      page,
      pageWorkspace,
      componentColorModeMenu,
    }) => {
      await pageWorkspace.open();
      await componentColorModeMenu.choose("dark");
      await expectDarkPage(page);

      // The inbox injects its stylesheet into the fragment it replaces on dismissal.
      await page.evaluate(() => {
        const fragment = document.createElement("div");
        fragment.id = "e2e-message-fragment";
        document.body.append(fragment);
        const stylesheet = document.createElement("link");
        stylesheet.rel = "stylesheet";
        stylesheet.href = "/styles/messages.css";
        fragment.append(stylesheet);
      });
      const fragment = page.locator("#e2e-message-fragment");
      await expect(fragment.locator('link[href*="/styles/dark/generated/styles/messages.css"]')).toHaveCount(1);
      await fragment.evaluate((node) => node.replaceChildren("No messages"));

      await expect(page.locator("link[data-dark-mode-last]")).toHaveCount(2);
      await expectDarkPage(page);
    });

    test("As a user, the Lab Tools dialog gets screen-only dark styles on its first theme switch", async ({
      page,
      pageWorkspace,
      componentTinyMcePluginDialog,
      secondTab,
    }) => {
      const cors = { "Access-Control-Allow-Origin": "*" };
      await page.route("**/tools/categories", (route) => route.fulfill({ headers: cors, json: ["calculator"] }));
      await page.route("**/tools/category/calculator", (route) =>
        route.fulfill({
          headers: cors,
          json: [{ name: "Dilution", description: "Calculate a dilution", uiUrl: "dilution" }],
        }),
      );
      await pageWorkspace.open();
      await pageWorkspace.createBasicDocument();
      const frame = await componentTinyMcePluginDialog.openUrl(
        "Lab Tools",
        "/scripts/externalTinymcePlugins/tools/rspaceTools.htm",
      );
      await expectLightMode(frame);
      await frame.getByRole("button", { name: "calculator" }).click();
      const label = frame.getByText("Calculate a dilution", { exact: true });
      await expect(label).toBeVisible();

      await secondTab.page.goto("/workspace");
      await secondTab.colorModeMenu.choose("dark");
      await expectDarkMode(frame);
      const labToolsDark = frame.locator('link[href*="/styles/dark/generated/styles/labtools.css"]');
      await expect(labToolsDark).toHaveAttribute("media", "screen");
      await expect(frame.locator('link[data-dark-mode-sheet]:not([media="screen"])')).toHaveCount(0);
      expect(await textContrast(label)).toBeGreaterThanOrEqual(4.5);
    });
  });

  test.describe("with an out-of-date mode cookie", () => {
    test.use({ colorMode: "dark" });

    test("As a user, the page stays hidden until the dark stylesheets it adds have loaded", async ({
      page,
      context,
      pageWorkspace,
    }) => {
      // Stored dark, but the cookie says light, so the server renders no dark stylesheets.
      await context.addCookies([{ name: MODE_COOKIE, value: "light", url: env.baseURL }]);
      await recordDarkSwitches(page);
      await pageWorkspace.open();
      await expectDarkPage(page);
      const switches = await darkSwitches(page);
      expect(switches.length).toBeGreaterThan(0);
      for (const change of switches) {
        expect(change.pendingSheets.length === 0 || change.hidden, JSON.stringify(change)).toBe(true);
      }
      await expect(page.locator("html")).not.toHaveAttribute("style", /visibility:\s*hidden/);
    });
  });

  test.describe("printing", () => {
    test.use({ colorMode: "dark" });

    for (const url of ["/workspace", "/gallery"]) {
      test(`As a user, printing ${url} is always light and leaves my mode alone`, async ({ page, secondTab }) => {
        await page.goto(url);
        await page.waitForLoadState("networkidle");
        await secondTab.page.goto("/workspace");
        await expectDarkPage(page);

        const duringPrint = await page.evaluate(() => {
          window.dispatchEvent(new Event("beforeprint"));
          return document.documentElement.className;
        });
        expect(duringPrint.split(/\s+/)).toContain("light");
        expect(duringPrint.split(/\s+/)).not.toContain("dark");
        expect(await backgroundLuminance(page.locator("body"))).toBeGreaterThan(0.8);
        expect(await storedMode(page)).toBe("dark");
        await expectDarkMode(secondTab.page);

        await page.evaluate(() => window.dispatchEvent(new Event("afterprint")));
        await expectDarkPage(page);

        await page.emulateMedia({ media: "print" });
        expect(await backgroundLuminance(page.locator("body")), "body background in print media").toBeGreaterThan(0.8);
      });
    }
  });

  test.describe("the editor", () => {
    test.describe("from dark", () => {
      test.use({ colorMode: "dark" });

      test("As a user, a plugin dialog follows my mode when it opens and when I switch", async ({
        page,
        pageWorkspace,
        componentTinyMcePluginDialog,
        secondTab,
      }) => {
        await pageWorkspace.open();
        await pageWorkspace.createBasicDocument();
        const frame = await componentTinyMcePluginDialog.openUrl(PLUGIN_TITLE, PLUGIN_URL);
        await expectDarkMode(frame);

        // The dialog is modal, so the mode changes from another tab.
        await secondTab.page.goto("/workspace");
        await secondTab.colorModeMenu.choose("light");
        await expectLightMode(page);
        await expectLightMode(frame);

        await secondTab.colorModeMenu.choose("dark");
        await expectDarkMode(page);
        await expectDarkMode(frame);
        const unloaded = await frame
          .locator("link[data-dark-mode-sheet]")
          .evaluateAll((links) => links.filter((link) => !(link as HTMLLinkElement).sheet).length);
        expect(unloaded).toBe(0);
      });
    });

    test.describe("from light", () => {
      test.use({ colorMode: "light" });

      test("As a user, an open editor switches to the dark skin and back while its content stays white", async ({
        page,
        pageWorkspace,
        componentColorModeMenu,
      }) => {
        await pageWorkspace.open();
        await pageWorkspace.createBasicDocument();
        const lightSkin = page.locator('link[href*="/skins/ui/oxide/"]');
        const darkSkin = page.locator('link[href*="/skins/ui/oxide-dark/"]');
        // TinyMCE's editing area is an iframe with no accessible name; its class is stable.
        const content = page.locator("iframe.tox-edit-area__iframe").first().contentFrame().locator("body");
        await expect(lightSkin).not.toHaveCount(0);
        await expect(darkSkin).toHaveCount(0);

        await componentColorModeMenu.choose("dark");
        await expectDarkMode(page);
        await expect(darkSkin).not.toHaveCount(0);
        await expect(lightSkin).toHaveCount(0);
        expect(await backgroundLuminance(content), "editor content background").toBeGreaterThan(0.9);

        await componentColorModeMenu.choose("light");
        await expectLightMode(page);
        await expect(lightSkin).not.toHaveCount(0);
        await expect(darkSkin).toHaveCount(0);
      });
    });
  });

  test.describe("user content", () => {
    test.use({ colorMode: "dark" });

    test("As a user, document and notebook content stays white in dark mode", async ({
      page,
      pageWorkspace,
      pageNotebook,
      clientDocuments,
      clientFolders,
    }) => {
      const doc = await clientDocuments.create({
        name: uniqueName("DarkModeContent"),
        fields: [{ content: "<p>Document text</p>" }],
      });
      await pageWorkspace.openDocument(doc.id);
      await expectDarkPage(page);
      // Legacy view-mode field container; it has no role or stable id.
      expect(await backgroundLuminance(page.locator(".textFieldViewModeDiv").first())).toBeGreaterThan(0.9);

      await createNotebook({ page, pageWorkspace, pageNotebook, clientDocuments, clientFolders });
      await expectDarkPage(page);
      // Legacy notebook entry container; it has no role or stable id.
      expect(await backgroundLuminance(page.locator(".journalPageContent").first())).toBeGreaterThan(0.9);
    });
  });

  test.describe("in a browser without CSS @scope", () => {
    test.use({ colorMode: "dark" });
    test.beforeEach(async ({ context }) => {
      await context.addInitScript(() => {
        delete (window as { CSSScopeRule?: unknown }).CSSScopeRule;
      });
    });

    test("As a user, pages React does not render stay light and the account menu says why", async ({
      page,
      pageWorkspace,
      componentColorModeMenu,
    }) => {
      await pageWorkspace.open();
      await expect(page.locator("html")).toHaveAttribute("data-dark-mode-unsupported", "");
      await expectLightMode(page);
      expect(await backgroundLuminance(page.locator("body"))).toBeGreaterThan(0.8);

      await componentColorModeMenu.open();
      const item = componentColorModeMenu.switchToDark;
      await expect(item).toBeDisabled();
      await expect(item).toContainText("This page needs a newer browser");
      await expect(componentColorModeMenu.items).toHaveCount(0);
      expect(await textContrast(item.getByText("Switch to dark mode", { exact: true }))).toBeGreaterThanOrEqual(4.5);
      expect(await textContrast(item.getByText("This page needs a newer browser"))).toBeGreaterThanOrEqual(4.5);
    });

    test("As a user, pages React renders still show dark", async ({ page }) => {
      await page.goto("/gallery");
      await page.waitForLoadState("networkidle");
      await expectDarkPage(page);
    });

    test.describe("when logged out", () => {
      test.use({ storageState: { cookies: [], origins: [] } });

      test("As a visitor, the Theme select is hidden", async ({ page, componentColorModeSelect }) => {
        await page.goto("/login");
        await expectLightMode(page);
        await expect(componentColorModeSelect.select).toBeHidden();
      });
    });
  });

  test.describe("the logged-out Theme select", () => {
    test.use({ storageState: { cookies: [], origins: [] } });

    test("As a visitor, I can choose a theme and it persists across a reload", async ({
      page,
      pageLogin,
      componentColorModeSelect,
    }) => {
      await recordDarkSwitches(page);
      await pageLogin.open();
      await expect(componentColorModeSelect.select).toHaveValue("system");
      await expectLightMode(page);

      await componentColorModeSelect.choose("Dark");
      await expectDarkPage(page);
      expect(await darkSwitches(page), "switches before the dark stylesheets loaded").toEqual([
        { pendingSheets: [], hidden: false },
      ]);
      await page.reload();
      await expectDarkPage(page);
      await expect(componentColorModeSelect.select).toHaveValue("dark");

      await componentColorModeSelect.choose("Light");
      await expectLightMode(page);
      await page.reload();
      await expectLightPageWithoutDarkSheets(page);
      await expect(componentColorModeSelect.select).toHaveValue("light");
    });
  });

  test.describe("AMOLED", () => {
    const AMOLED_PAGES: PageUnderTest[] = [
      path("Gallery", "/gallery"),
      path("Workspace", "/workspace"),
      USER_PAGES[1], // the document editor
    ];

    test.describe("pages", () => {
      test.use({ colorMode: "amoled" });
      for (const entry of AMOLED_PAGES) {
        test(`As a user, I see ${entry.name} black with legible text`, async ({
          page,
          pageErrors,
          pageWorkspace,
          pageNotebook,
          clientDocuments,
          clientFolders,
        }) => {
          await entry.open({ page, pageWorkspace, pageNotebook, clientDocuments, clientFolders });
          await expectAmoledPage(page);
          expect(await colourContrastViolations(page)).toEqual([]);
          expect(pageErrors).toEqual([]);
        });
      }

      test.describe("as a sysadmin", () => {
        test.use({ storageState: storageStatePath(SYSADMIN.username) });

        test("As a sysadmin, I see the System users page black with legible text", async ({ page, pageErrors }) => {
          await path("the System users page", "/system").open({ page } as Setup);
          await expectAmoledPage(page);
          expect(await colourContrastViolations(page)).toEqual([]);
          expect(pageErrors).toEqual([]);
        });
      });

      test.describe("when logged out", () => {
        test.use({ storageState: { cookies: [], origins: [] } });

        test("As a visitor, I see the login page black with legible text, and the Theme select says AMOLED", async ({
          page,
          pageErrors,
          componentColorModeSelect,
        }) => {
          await path("the login page", "/login").open({ page } as Setup);
          await expectAmoledPage(page);
          await expect(componentColorModeSelect.select).toHaveValue("amoled");
          expect(await colourContrastViolations(page)).toEqual([]);
          expect(pageErrors).toEqual([]);
        });
      });
    });

    test.describe("switching", () => {
      test.use({ colorMode: "dark" });

      test("As a user, I can switch from dark to AMOLED and back without a reload, and my other tabs follow", async ({
        page,
        pageWorkspace,
        componentColorModeMenu,
        secondTab,
      }) => {
        await pageWorkspace.open();
        await secondTab.page.goto("/gallery");
        await secondTab.page.waitForLoadState("networkidle");
        await expectPlainDarkMode(secondTab.page);
        await page.evaluate(() => {
          (window as unknown as { e2eNotReloaded: boolean }).e2eNotReloaded = true;
        });

        await componentColorModeMenu.choose("amoled");
        await expectAmoledPage(page);
        await expectAmoledPage(secondTab.page);
        expect(await storedMode(page)).toBe("dark");
        expect(await storedDarkScheme(page)).toBe("amoled");
        expect(await modeCookie(page)).toBe("amoled");
        await componentColorModeMenu.open();
        await expect(componentColorModeMenu.item("amoled")).toHaveAttribute("aria-checked", "true");
        await expect(componentColorModeMenu.item("dark")).toHaveAttribute("aria-checked", "false");
        await componentColorModeMenu.close();

        await componentColorModeMenu.choose("dark");
        await expectPlainDarkMode(page);
        await expectPlainDarkMode(secondTab.page);
        expect(await backgroundLuminance(page.locator("body"))).toBeGreaterThan(0);
        expect(await storedDarkScheme(page)).toBe("dark");
        expect(await modeCookie(page)).toBe("dark");

        // From AMOLED, system mode on a light system shows light, never AMOLED.
        await componentColorModeMenu.choose("amoled");
        await expectAmoledMode(page);
        await componentColorModeMenu.choose("system");
        await expectLightMode(page);
        await expectLightMode(secondTab.page);
        await page.emulateMedia({ colorScheme: "dark" });
        await expectPlainDarkMode(page);
        expect(await storedDarkScheme(page)).toBe("dark");

        expect(await page.evaluate(() => (window as unknown as { e2eNotReloaded?: boolean }).e2eNotReloaded)).toBe(
          true,
        );
      });
    });

    test.describe("with a leftover AMOLED scheme in system mode", () => {
      test.use({ colorMode: "system" });

      test("As a user on a dark system, I see plain dark, not AMOLED", async ({ page, context, pageWorkspace }) => {
        // Only in top-level documents: Workspace's iframes load after the page
        // has reset the key, and would otherwise write it back.
        await context.addInitScript(() => {
          if (window === window.top) window.localStorage.setItem("mui-color-scheme-dark", "amoled");
        });
        await page.emulateMedia({ colorScheme: "dark" });
        await page.goto("/gallery");
        await page.waitForLoadState("networkidle");
        await expectPlainDarkMode(page);
        await pageWorkspace.open();
        await expectPlainDarkMode(page);
        expect(await storedDarkScheme(page)).toBe("dark");
      });
    });

    test.describe("with an out-of-date mode cookie", () => {
      test.use({ colorMode: "amoled" });

      test("As a user, the page stays hidden until the dark stylesheets it adds have loaded, then shows AMOLED", async ({
        page,
        context,
        pageWorkspace,
      }) => {
        await context.addCookies([{ name: MODE_COOKIE, value: "light", url: env.baseURL }]);
        await recordDarkSwitches(page);
        await pageWorkspace.open();
        await expectAmoledPage(page);
        for (const change of await darkSwitches(page)) {
          expect(change.pendingSheets.length === 0 || change.hidden, JSON.stringify(change)).toBe(true);
        }
        expect(await modeCookie(page)).toBe("amoled");
      });
    });

    test.describe("printing", () => {
      test.use({ colorMode: "amoled" });

      for (const url of ["/workspace", "/gallery"]) {
        test(`As a user, printing ${url} in AMOLED is light and leaves my mode alone`, async ({ page, secondTab }) => {
          await page.goto(url);
          await page.waitForLoadState("networkidle");
          await secondTab.page.goto("/workspace");
          await expectAmoledPage(page);
          const before = {
            mode: await storedMode(page),
            scheme: await storedDarkScheme(page),
            cookie: await modeCookie(page),
          };

          const duringPrint = await page.evaluate(() => {
            window.dispatchEvent(new Event("beforeprint"));
            return document.documentElement.className;
          });
          expect(duringPrint.split(/\s+/)).toContain("light");
          expect(duringPrint.split(/\s+/)).not.toContain("amoled");
          expect(await backgroundLuminance(page.locator("body"))).toBeGreaterThan(0.8);
          await expectAmoledMode(secondTab.page);

          await page.evaluate(() => window.dispatchEvent(new Event("afterprint")));
          await expectAmoledPage(page);
          expect({
            mode: await storedMode(page),
            scheme: await storedDarkScheme(page),
            cookie: await modeCookie(page),
          }).toEqual(before);
        });
      }
    });
  });
});
