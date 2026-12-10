import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/useWhoAmI";
import "@/__tests__/__mocks__/useWebSocketNotifications";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { stubAppChrome, uiNavigationData } from "@/__tests__/helpers/appChrome";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import axios from "@/common/axios";
import { SimplePageWithAppBar } from "@/components/AppBar/index.story";
import { LIGHTHOUSE_LOAD_TIMEOUT_MS, resetLighthouseForTests } from "../lighthouse";

const mockAxios = new MockAdapter(axios);

/*
 * The widget is a third-party script with no accessible representation, so
 * these tests look for its script element directly.
 */
function lighthouseScripts(): HTMLScriptElement[] {
  return Array.from(
    document.head.querySelectorAll<HTMLScriptElement>('script[src^="https://lighthouse.helpdocs.io/"]'),
  );
}

function stubLighthouse() {
  const lighthouse = { show: vi.fn(), hide: vi.fn(), showButton: vi.fn(), hideButton: vi.fn() };
  window.Lighthouse = lighthouse;
  return lighthouse;
}

function expectDocumentationLink() {
  return waitFor(() => {
    expect(screen.getByRole("menuitem", { name: /common:helpDocs.documentation/ })).toHaveAttribute(
      "href",
      "https://researchspace.helpdocs.io",
    );
  });
}

describe("HelpDocs", () => {
  beforeEach(() => {
    mockAxios.reset();
    stubAppChrome(mockAxios);
    mockAxios.onAny().reply(200, {});
  });

  afterEach(() => {
    mockAxios.reset();
    for (const script of lighthouseScripts()) script.remove();
    resetLighthouseForTests();
    // @ts-expect-error The widget defines this global when it loads
    delete window.Lighthouse;
  });

  test("Does not load the help widget before help is requested", async () => {
    render(<SimplePageWithAppBar />);
    await waitFor(() => {
      expect(mockAxios.history.get.some(({ url }) => url === "/livechatProperties")).toBe(true);
    });

    expect(lighthouseScripts()).toHaveLength(0);
  });

  test("Loads the help widget once and opens it on every Help click", async () => {
    const user = userEvent.setup();
    render(<SimplePageWithAppBar />);
    const help = screen.getByRole("button", { name: "common:helpDocs.openHelp" });

    await user.click(help);
    expect(lighthouseScripts()).toHaveLength(1);
    const lighthouse = stubLighthouse();
    window.hdlh.onReady();
    await waitFor(() => {
      expect(lighthouse.show).toHaveBeenCalledTimes(1);
    });

    await user.click(help);
    await waitFor(() => {
      expect(lighthouse.show).toHaveBeenCalledTimes(2);
    });
    expect(lighthouseScripts()).toHaveLength(1);
  });

  test("When the widget script fails to load, Help offers a link to the documentation site", async () => {
    onTestFinished(silenceConsole(["warn"], ["Falling back to the documentation site"]));
    const user = userEvent.setup();
    render(<SimplePageWithAppBar />);

    await user.click(screen.getByRole("button", { name: "common:helpDocs.openHelp" }));
    lighthouseScripts()[0].dispatchEvent(new Event("error"));

    await expectDocumentationLink();
    expect(screen.getByRole("menuitem", { name: /common:helpDocs.documentation/ })).toHaveAttribute("target", "_blank");
  });

  test("When the widget does not become ready in time, Help offers a link to the documentation site", async () => {
    onTestFinished(silenceConsole(["warn"], ["Falling back to the documentation site"]));
    vi.useFakeTimers({ shouldAdvanceTime: true });
    onTestFinished(() => {
      vi.useRealTimers();
    });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    render(<SimplePageWithAppBar />);

    await user.click(screen.getByRole("button", { name: "common:helpDocs.openHelp" }));
    vi.advanceTimersByTime(LIGHTHOUSE_LOAD_TIMEOUT_MS);

    await expectDocumentationLink();
  });

  describe("With extra help links", () => {
    beforeEach(() => {
      mockAxios.reset();
      stubAppChrome(mockAxios);
      // Replaces the default navigation data registered by stubAppChrome.
      mockAxios.onGet("/api/v1/userDetails/uiNavigationData").reply(200, {
        ...uiNavigationData(),
        extraHelpLinks: [{ label: "Local guide", url: "https://example.com/guide" }],
      });
      mockAxios.onAny().reply(200, {});
    });

    test("The extra links are ordinary links that do not need the widget", async () => {
      const user = userEvent.setup();
      render(<SimplePageWithAppBar />);

      const help = screen.getByRole("button", { name: "common:helpDocs.openHelp" });
      await waitFor(() => {
        expect(help).toHaveAttribute("aria-haspopup", "menu");
      });

      await user.click(help);

      expect(screen.getByRole("menuitem", { name: "Local guide" })).toHaveAttribute(
        "href",
        "https://example.com/guide",
      );
      expect(lighthouseScripts()).toHaveLength(0);
    });

    test("When the widget script fails to load, the menu reopens with a link to the documentation site", async () => {
      onTestFinished(silenceConsole(["warn"], ["Falling back to the documentation site"]));
      const user = userEvent.setup();
      render(<SimplePageWithAppBar />);
      const help = screen.getByRole("button", { name: "common:helpDocs.openHelp" });
      await waitFor(() => {
        expect(help).toHaveAttribute("aria-haspopup", "menu");
      });

      await user.click(help);
      await user.click(screen.getByRole("menuitem", { name: /common:helpDocs.documentation/ }));
      lighthouseScripts()[0].dispatchEvent(new Event("error"));

      await expectDocumentationLink();
    });
  });
});
