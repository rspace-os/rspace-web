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

describe("Structured document toolbar entrypoint", () => {
  let cleanup = () => {};

  beforeEach(() => {
    server.use(
      http.get("/dashboard/ajax/poll", () =>
        HttpResponse.json({ data: { notificationCount: 0, messageCount: 0, specialMessageCount: 0 } }),
      ),
      http.get("/userform/ajax/inventoryOauthToken", () => HttpResponse.json({ data: "test-token" })),
      ...appShellHandlers(),
    );
  });

  afterEach(() => {
    cleanup();
    i18n.isInitialized = true;
    vi.restoreAllMocks();
  });

  test("mounts once, after DOM ready, i18next initialisation and its namespace, then dispatches ReactToolbarMounted once", async () => {
    const toolbar = mountToolbarContainer();
    cleanup = toolbar.cleanup;
    const translations = holdTranslations();

    await import("../StructuredDocument/StructuredDocumentToolbarEntrypoint");
    await settle();
    expect(toolbar.container).toBeEmptyDOMElement();

    latePage.win.dispatchEvent(new Event("load"));
    await settle();
    expect(toolbar.container).toBeEmptyDOMElement();

    translations.initialise();
    await settle();
    // Empty rather than the Skeleton: the root is not created until the gate opens.
    expect(toolbar.container).toBeEmptyDOMElement();
    expect(toolbar.mountedEventCount()).toBe(0);

    translations.loadNamespace("common");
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
