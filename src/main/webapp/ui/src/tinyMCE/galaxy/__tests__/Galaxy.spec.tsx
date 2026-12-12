import { act, cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, type MockInstance, onTestFinished, test, vi } from "vitest";
import { worker } from "@/__tests__/browserMocks";
import Galaxy, { type AttachedRecords } from "../Galaxy";
import { GalaxyPage } from "./pageObjects/GalaxyPage";

/*
 * Galaxy runs in a TinyMCE dialog iframe and talks to the editor in its parent
 * window. The test iframe's parent stands in for that window.
 */
type EditorHost = { tinymce?: { activeEditor: typeof editor } };
const galaxyUsedHandlers = new Set<() => void>();
const editor = {
  id: "rtf_1",
  on: (eventName: string, handler: () => void) => {
    if (eventName === "galaxy-used") galaxyUsedHandlers.add(handler);
  },
  off: (eventName: string, handler: () => void) => {
    if (eventName === "galaxy-used") galaxyUsedHandlers.delete(handler);
  },
};
const clickGalaxyToolbarButton = () =>
  act(() => {
    for (const handler of galaxyUsedHandlers) handler();
  });

const attachment = (id: string): AttachedRecords => {
  const html = document.createElement("span");
  html.textContent = `${id}.txt`;
  return { id, html };
};

// numeric keys come first in object order, so the US server is listed first
const integrationInfoHandler = http.get("/integration/integrationInfo", () =>
  HttpResponse.json({
    data: {
      options: {
        GALAXY_CONFIGURED_SERVERS: [],
        "7": { GALAXY_ALIAS: "galaxy us server", GALAXY_URL: "https://usegalaxy.org" },
        "8": { GALAXY_ALIAS: "galaxy eu server", GALAXY_URL: "https://usegalaxy.eu" },
      },
    },
  }),
);

const uploadRequests: Array<URL> = [];
const uploadHandler = http.post("/apps/galaxy/setUpDataInGalaxyFor", ({ request }) => {
  uploadRequests.push(new URL(request.url));
  return HttpResponse.json({ id: "history1", name: "Uploaded history" });
});

const galaxy = new GalaxyPage();
let postMessageSpy: MockInstance<Window["postMessage"]>;
const mceActions = () => postMessageSpy.mock.calls.map(([message]) => (message as { mceAction: string }).mceAction);

beforeEach(() => {
  uploadRequests.length = 0;
  galaxyUsedHandlers.clear();
  (window.parent as unknown as EditorHost).tinymce = { activeEditor: editor };
  postMessageSpy = vi.spyOn(window.parent, "postMessage");
  worker.use(integrationInfoHandler, uploadHandler);
});

afterEach(() => {
  cleanup();
  postMessageSpy.mockRestore();
  delete (window.parent as unknown as EditorHost).tinymce;
});

describe("Galaxy dialog", () => {
  test("keeps the saved server choice when it is not the first server", async () => {
    localStorage.setItem("galaxyServerChoice", JSON.stringify("galaxy eu server"));
    render(<Galaxy fieldId="1" recordId="2" attachedFileInfo={[attachment("first")]} />);

    await expect.element(galaxy.server("galaxy eu server")).toBeChecked();
    await expect.element(galaxy.server("galaxy us server")).not.toBeChecked();
    expect(localStorage.getItem("galaxyServerChoice")).toBe(JSON.stringify("galaxy eu server"));
  });

  test("Select all uploads every attachment", async () => {
    render(<Galaxy fieldId="1" recordId="2" attachedFileInfo={[attachment("first"), attachment("second")]} />);
    await expect.element(galaxy.server("galaxy eu server")).toBeVisible();

    await galaxy.selectAll();
    await expect.poll(() => mceActions().at(-1)).toBe("data-selected");
    await clickGalaxyToolbarButton();

    await expect.element(galaxy.historyLink).toBeVisible();
    expect(uploadRequests.map((url) => url.searchParams.get("selectedAttachmentIds"))).toEqual(["first,second"]);
  });

  test("a failed upload clears the progress and shows an error", async () => {
    worker.use(http.post("/apps/galaxy/setUpDataInGalaxyFor", () => HttpResponse.error()));
    render(<Galaxy fieldId="1" recordId="2" attachedFileInfo={[attachment("first")]} />);
    await galaxy.selectFirstRow();

    await clickGalaxyToolbarButton();

    await expect.element(galaxy.errorAlert).toBeVisible();
    await expect.element(galaxy.uploadProgress).not.toBeInTheDocument();
    expect(mceActions()).toEqual(expect.arrayContaining(["uploading-complete", "enableClose"]));
  });

  test("listens for the toolbar button once and stops when the dialog closes", async () => {
    const pageNotifications: Array<unknown> = [];
    const notePageNotification = (event: Event) => pageNotifications.push((event as CustomEvent).detail);
    window.parent.addEventListener("galaxy-used", notePageNotification);
    onTestFinished(() => window.parent.removeEventListener("galaxy-used", notePageNotification));
    render(<Galaxy fieldId="1" recordId="2" attachedFileInfo={[attachment("first")]} />);
    await expect.element(galaxy.server("galaxy eu server")).toBeVisible();
    await galaxy.selectFirstRow();
    await expect.poll(() => mceActions().at(-1)).toBe("data-selected");

    expect(galaxyUsedHandlers.size).toBe(1);
    await clickGalaxyToolbarButton();
    expect(pageNotifications).toEqual([{ fieldId: "rtf_1" }]);

    window.dispatchEvent(new PageTransitionEvent("pagehide"));
    expect(galaxyUsedHandlers.size).toBe(0);
  });
});
