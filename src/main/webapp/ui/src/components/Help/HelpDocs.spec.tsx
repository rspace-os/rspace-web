import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { worker } from "@/__tests__/browserMocks";
import { SimplePageWithAppBar } from "@/components/AppBar/index.story";
import { resetLighthouseForTests } from "./lighthouse";
import { HelpDocsPage } from "./pageObjects/HelpDocsPage";

const pageObj = new HelpDocsPage();

const LIGHTHOUSE_SCRIPT = "https://lighthouse.helpdocs.io/load";

/*
 * Stands in for the real widget: defines the Lighthouse API and reports ready,
 * as the HelpDocs script does once it has loaded.
 */
const FAKE_WIDGET = `
  window.lighthouseShown = 0;
  window.Lighthouse = {
    show: function () { window.lighthouseShown += 1; },
    hide: function () {},
    showButton: function () {},
    hideButton: function () {},
  };
  window.hdlh.onReady();
`;

declare global {
  interface Window {
    lighthouseShown?: number;
  }
}

let scriptRequests = 0;

beforeEach(() => {
  scriptRequests = 0;
});

afterEach(() => {
  cleanup();
  for (const script of document.head.querySelectorAll('script[src^="https://lighthouse.helpdocs.io/"]')) {
    script.remove();
  }
  resetLighthouseForTests();
  // @ts-expect-error The widget defines this global when it loads
  delete window.Lighthouse;
  delete window.lighthouseShown;
});

describe("HelpDocs", () => {
  test("Help loads the widget once and opens it", async () => {
    worker.use(
      http.get(LIGHTHOUSE_SCRIPT, () => {
        scriptRequests += 1;
        return HttpResponse.text(FAKE_WIDGET, { headers: { "Content-Type": "text/javascript" } });
      }),
    );
    render(<SimplePageWithAppBar />);

    await pageObj.openHelp();
    await expect.poll(() => window.lighthouseShown).toBe(1);
    await pageObj.openHelp();
    await expect.poll(() => window.lighthouseShown).toBe(2);

    expect(scriptRequests).toBe(1);
  });

  describe("When the widget script is blocked", () => {
    beforeEach(() => {
      worker.use(
        http.get(LIGHTHOUSE_SCRIPT, () => {
          scriptRequests += 1;
          return HttpResponse.error();
        }),
      );
    });

    test("Help offers a link to the documentation site", async () => {
      render(<SimplePageWithAppBar />);

      await pageObj.openHelp();

      await expect.element(pageObj.documentation).toHaveAttribute("href", "https://researchspace.helpdocs.io");
      await expect.element(pageObj.documentation).toHaveAttribute("target", "_blank");
    });

    test("Help via the menu offers a link to the documentation site", async () => {
      worker.use(
        http.get("/api/v1/userDetails/uiNavigationData", () =>
          HttpResponse.json({
            userDetails: {
              email: "user1a@researchspace.com",
              orcidId: null,
              orcidAvailable: false,
              fullName: "Test User",
              username: "user1a",
              profileImgSrc: null,
            },
            visibleTabs: { published: false, inventory: true, system: false, myLabGroups: true },
            extraHelpLinks: [{ label: "Local guide", url: "https://example.com/guide" }],
            bannerImgSrc: "",
            operatedAs: false,
            nextMaintenance: null,
          }),
        ),
      );
      render(<SimplePageWithAppBar />);
      await expect.element(pageObj.help).toHaveAttribute("aria-haspopup", "menu");

      await pageObj.openHelp();
      await pageObj.openDocumentation();

      await expect.element(pageObj.documentation).toHaveAttribute("href", "https://researchspace.helpdocs.io");
      expect(scriptRequests).toBe(1);
    });
  });
});
