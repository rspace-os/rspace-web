import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import "@/__tests__/__mocks__/useWhoAmI";
import "@/__tests__/__mocks__/useWebSocketNotifications";
import { Intercom } from "@intercom/messenger-js-sdk";
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { uiNavigationData } from "@/__tests__/helpers/appChrome";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import { SimplePageWithAppBar } from "@/components/AppBar/index.story";
import { LIGHTHOUSE_LOAD_TIMEOUT_MS, resetLighthouseForTests } from "../lighthouse";

vi.mock("@intercom/messenger-js-sdk", () => ({
  Intercom: vi.fn(() => {
    window.Intercom = vi.fn() as unknown as typeof window.Intercom;
  }),
}));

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

function helpButton() {
  return screen.getByRole("button", { name: "common:helpDocs.openHelp" });
}

function expectDocumentationLink() {
  return waitFor(() => {
    expect(screen.getByRole("menuitem", { name: /common:helpDocs.documentation/ })).toHaveAttribute(
      "href",
      "https://researchspace.helpdocs.io",
    );
  });
}

function useFakeTimers() {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  onTestFinished(() => {
    vi.useRealTimers();
  });
  return userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
}

let navigationDataRequests = 0;

function serveAppChrome({
  extraHelpLinks = [],
  livechat = () => HttpResponse.json({ livechatEnabled: false }),
}: {
  extraHelpLinks?: { label: string; url: string }[];
  livechat?: () => Response | Promise<Response>;
} = {}) {
  server.use(
    http.get("/api/v1/userDetails/uiNavigationData", () => {
      navigationDataRequests += 1;
      return HttpResponse.json({ ...uiNavigationData(), extraHelpLinks });
    }),
    http.get("/session/ajax/livechatProperties", livechat),
  );
}

describe("HelpDocs", () => {
  beforeEach(() => {
    navigationDataRequests = 0;
  });

  afterEach(() => {
    for (const script of lighthouseScripts()) script.remove();
    resetLighthouseForTests();
    // @ts-expect-error The widget defines this global when it loads
    delete window.Lighthouse;
    Reflect.deleteProperty(window, "Intercom");
  });

  test("Does not load the help widget before help is requested", async () => {
    let livechatRequested = false;
    serveAppChrome({
      livechat: () => {
        livechatRequested = true;
        return HttpResponse.json({ livechatEnabled: false });
      },
    });
    render(<SimplePageWithAppBar />);
    await waitFor(() => {
      expect(livechatRequested).toBe(true);
    });

    expect(lighthouseScripts()).toHaveLength(0);
    expect(navigationDataRequests).toBe(1);
  });

  test("Loads the help widget once, showing that it is busy, and opens it on every Help click", async () => {
    serveAppChrome();
    const user = userEvent.setup();
    render(<SimplePageWithAppBar />);

    await user.click(helpButton());
    expect(lighthouseScripts()).toHaveLength(1);
    expect(helpButton()).toHaveAttribute("aria-busy", "true");
    const lighthouse = stubLighthouse();
    act(() => {
      window.hdlh.onReady();
    });
    await waitFor(() => {
      expect(lighthouse.show).toHaveBeenCalledTimes(1);
    });
    expect(helpButton()).toHaveAttribute("aria-busy", "false");

    await user.click(helpButton());
    await waitFor(() => {
      expect(lighthouse.show).toHaveBeenCalledTimes(2);
    });
    expect(lighthouseScripts()).toHaveLength(1);
  });

  test("When the widget does not become ready in time, Help offers a link to the documentation site", async () => {
    onTestFinished(silenceConsole(["warn"], ["Falling back to the documentation site"]));
    serveAppChrome();
    const user = useFakeTimers();
    render(<SimplePageWithAppBar />);

    await user.click(helpButton());
    act(() => {
      vi.advanceTimersByTime(LIGHTHOUSE_LOAD_TIMEOUT_MS);
    });

    await expectDocumentationLink();
    expect(screen.getByRole("menuitem", { name: /common:helpDocs.documentation/ })).toHaveAttribute("target", "_blank");
  });

  test("A widget that becomes ready after the fallback opens on the next Help click", async () => {
    onTestFinished(silenceConsole(["warn"], ["Falling back to the documentation site"]));
    serveAppChrome();
    const user = useFakeTimers();
    render(<SimplePageWithAppBar />);

    await user.click(helpButton());
    act(() => {
      vi.advanceTimersByTime(LIGHTHOUSE_LOAD_TIMEOUT_MS);
    });
    await expectDocumentationLink();
    await user.keyboard("{Escape}");

    const lighthouse = stubLighthouse();
    act(() => {
      window.hdlh.onReady();
    });
    await user.click(helpButton());

    await waitFor(() => {
      expect(lighthouse.show).toHaveBeenCalledTimes(1);
    });
    expect(lighthouseScripts()).toHaveLength(1);
  });

  describe("Live chat", () => {
    let respondToLivechat: (enabled: boolean) => void = () => {};

    beforeEach(() => {
      const livechatEnabled = new Promise<boolean>((resolve) => {
        respondToLivechat = resolve;
      });
      serveAppChrome({
        livechat: async () =>
          HttpResponse.json({
            livechatEnabled: await livechatEnabled,
            livechatServerKey: "key",
            livechatUserId: "user1a",
          }),
      });
    });

    test("Help clicked before live chat is known still hands the contact page to Intercom once it is", async () => {
      const open = vi.spyOn(window, "open").mockReturnValue(null);
      onTestFinished(() => {
        open.mockRestore();
      });
      const user = userEvent.setup();
      render(<SimplePageWithAppBar />);

      await user.click(helpButton());
      stubLighthouse();
      act(() => {
        window.hdlh.onReady();
      });
      window.hdlh.onNavigate({ page: "contact" });
      respondToLivechat(true);

      await waitFor(() => {
        expect(window.Intercom).toHaveBeenCalledWith("onShow", expect.any(Function));
      });
      expect(window.Intercom).toHaveBeenCalledWith("onHide", expect.any(Function));
      expect(vi.mocked(Intercom)).toHaveBeenCalledWith(expect.objectContaining({ app_id: "key" }));
      expect(open).not.toHaveBeenCalled();
    });

    test("Help clicked before live chat is known opens an email once live chat proves disabled", async () => {
      const open = vi.spyOn(window, "open").mockReturnValue(null);
      onTestFinished(() => {
        open.mockRestore();
      });
      const user = userEvent.setup();
      render(<SimplePageWithAppBar />);

      await user.click(helpButton());
      const lighthouse = stubLighthouse();
      act(() => {
        window.hdlh.onReady();
      });
      window.hdlh.onNavigate({ page: "contact" });
      respondToLivechat(false);

      await waitFor(() => {
        expect(open).toHaveBeenCalledWith("mailto:support@researchspace.com", "_blank");
      });
      expect(lighthouse.hide).toHaveBeenCalled();
    });
  });

  describe("With extra help links", () => {
    test("The extra links are ordinary links that do not need the widget", async () => {
      serveAppChrome({ extraHelpLinks: [{ label: "Local guide", url: "https://example.com/guide" }] });
      const user = userEvent.setup();
      render(<SimplePageWithAppBar />);

      await waitFor(() => {
        expect(helpButton()).toHaveAttribute("aria-haspopup", "menu");
      });

      await user.click(helpButton());

      expect(screen.getByRole("menuitem", { name: "Local guide" })).toHaveAttribute(
        "href",
        "https://example.com/guide",
      );
      expect(lighthouseScripts()).toHaveLength(0);
    });
  });
});
