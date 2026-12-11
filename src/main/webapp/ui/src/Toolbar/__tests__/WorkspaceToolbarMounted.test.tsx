import "@/__tests__/__mocks__/matchMedia";
import { waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { appShellHandlers } from "@/__tests__/mswAppShellHandlers";
import { server } from "@/__tests__/mswServer";
import i18n from "@/modules/common/i18n";
import { holdTranslations, latePage, mountToolbarContainer, settle } from "./toolbarMountTestHelpers";

vi.mock("@/util/domReady", async (importOriginal) =>
  (await import("./toolbarMountTestHelpers")).lateDomReadyModule(importOriginal),
);

/*
 * On the workspace page no legacy code creates the toolbar root, so the
 * entrypoint's gated call is the real first mount.
 */
describe("Workspace toolbar entrypoint", () => {
  let cleanup = () => {};

  beforeEach(() => {
    server.use(
      http.get("/dashboard/ajax/poll", () =>
        HttpResponse.json({ data: { notificationCount: 0, messageCount: 0, specialMessageCount: 0 } }),
      ),
      http.get("/userform/ajax/inventoryOauthToken", () => HttpResponse.json({ data: "test-token" })),
      http.get("/integration/integrationInfo", () =>
        HttpResponse.json({
          data: { name: "CHEMISTRY", displayName: "Chemistry", available: false, enabled: false, options: {} },
        }),
      ),
      http.get("/deploymentproperties/ajax/property", () => HttpResponse.json(false)),
      ...appShellHandlers(),
    );
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    i18n.isInitialized = true;
    vi.restoreAllMocks();
  });

  test("mounts once, after DOM ready, i18next initialisation and its namespaces, then dispatches ReactToolbarMounted once", async () => {
    const toolbar = mountToolbarContainer();
    cleanup = toolbar.cleanup;
    const translations = holdTranslations();
    // Globals that workspace.jsp and its legacy scripts provide.
    vi.stubGlobal("workspaceSettings", { operator: "AND", parentFolderId: 1, options: [], terms: [] });
    vi.stubGlobal("$", () => ({ on: () => {} }));

    await import("../Workspace/WorkspaceToolbarEntrypoint");
    await settle();
    expect(toolbar.container).toBeEmptyDOMElement();

    latePage.win.dispatchEvent(new Event("load"));
    await settle();
    expect(toolbar.container).toBeEmptyDOMElement();

    translations.initialise();
    translations.loadNamespace("common");
    await settle();
    // Empty rather than the Skeleton: the root is not created until the gate opens.
    expect(toolbar.container).toBeEmptyDOMElement();
    expect(toolbar.mountedEventCount()).toBe(0);

    translations.loadNamespace("workspace");
    await waitFor(() => {
      expect(toolbar.mountedEventCount()).toBe(1);
    });
    expect(toolbar.container).not.toBeEmptyDOMElement();

    latePage.win.dispatchEvent(new Event("load"));
    latePage.doc.dispatchEvent(new Event("DOMContentLoaded"));
    await settle();
    expect(toolbar.mountedEventCount()).toBe(1);
  });
});
