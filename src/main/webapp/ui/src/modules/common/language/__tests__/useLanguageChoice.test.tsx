import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, type Mock, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { getGetMyLanguagePreferenceQueryKey } from "@/modules/common/api/v2/generated/users/users";
import {
  LanguageChoiceProvider,
  PrefetchLanguagePreference,
  useLanguageChoice,
  useLanguagePreference,
} from "../useLanguageChoice";
import { LANGUAGE_PREFERENCE_URL, languagePreference } from "./languageMocks";

function Chooser({ choice }: { choice: string }) {
  const current = useLanguagePreference();
  const { save, isSaving, error } = useLanguageChoice();
  return (
    <>
      <p>{`chosen: ${current.language ?? "automatic"}`}</p>
      {error ? <p role="alert">{error.message}</p> : null}
      <button type="button" disabled={isSaving} onClick={() => save(choice)}>
        {"Save"}
      </button>
    </>
  );
}

const newQueryClient = () => new QueryClient({ defaultOptions: { queries: { retry: false } } });

function renderChooser(choice: string, queryClient = newQueryClient()) {
  return render(
    <QueryClientProvider client={queryClient}>
      <LanguageChoiceProvider reload={reload}>
        <Chooser choice={choice} />
      </LanguageChoiceProvider>
    </QueryClientProvider>,
  );
}

/** Renders the app bar's prefetch on its own, as a page does before any menu opens. */
function prefetch(queryClient: QueryClient) {
  render(
    <QueryClientProvider client={queryClient}>
      <PrefetchLanguagePreference />
    </QueryClientProvider>,
  );
}

let reload: Mock<() => void>;

beforeEach(() => {
  document.documentElement.lang = "en-US";
  reload = vi.fn<() => void>();
});

afterEach(() => {
  document.documentElement.lang = "";
});

describe("useLanguageChoice", () => {
  test("reads the preference once when the menu mounts within a minute of the page's prefetch", async () => {
    let reads = 0;
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => {
        reads += 1;
        return HttpResponse.json(languagePreference());
      }),
    );
    const queryClient = newQueryClient();
    prefetch(queryClient);
    await vi.waitFor(() => expect(queryClient.isFetching()).toBe(0));
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(Date.now() + 30_000);
    try {
      renderChooser("en-US", queryClient);

      expect(await screen.findByText("chosen: automatic")).toBeInTheDocument();
      await vi.waitFor(() => expect(queryClient.isFetching()).toBe(0));
      expect(reads).toBe(1);
    } finally {
      vi.useRealTimers();
    }
  });

  test("shows the cached choice, then reads it again, when the menu opens more than a minute later", async () => {
    let stored = languagePreference();
    let reads = 0;
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => {
        reads += 1;
        return HttpResponse.json(stored);
      }),
    );
    const queryClient = newQueryClient();
    prefetch(queryClient);
    await vi.waitFor(() => expect(queryClient.isFetching()).toBe(0));
    // Another tab saves English meanwhile.
    stored = languagePreference({ language: "en-US" });
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(Date.now() + 61_000);
    try {
      renderChooser("en-US", queryClient);

      expect(screen.getByText("chosen: automatic")).toBeInTheDocument();
      expect(await screen.findByText("chosen: en-US")).toBeInTheDocument();
      expect(reads).toBe(2);
    } finally {
      vi.useRealTimers();
    }
  });

  test("keeps the prefetched preference while no menu is open", async () => {
    server.use(http.get(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference())));
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "Date"], shouldAdvanceTime: true });
    try {
      const queryClient = newQueryClient();
      prefetch(queryClient);
      await vi.waitFor(() => expect(queryClient.isFetching()).toBe(0));

      await vi.advanceTimersByTimeAsync(10 * 60_000);

      expect(queryClient.getQueryData(getGetMyLanguagePreferenceQueryKey())).toEqual(languagePreference());
    } finally {
      vi.useRealTimers();
    }
  });

  test("reloads when the saved language differs from the page's", async () => {
    const user = userEvent.setup();
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference())),
      http.put(LANGUAGE_PREFERENCE_URL, () =>
        HttpResponse.json(languagePreference({ language: "de-DE", effectiveLanguage: "de-DE" })),
      ),
    );
    renderChooser("de-DE");

    await user.click(await screen.findByRole("button", { name: "Save" }));

    await vi.waitFor(() => expect(reload).toHaveBeenCalledOnce());
  });

  test("keeps the page and shows the saved choice when the page's language does not change", async () => {
    const user = userEvent.setup();
    let saved: unknown;
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference())),
      http.put(LANGUAGE_PREFERENCE_URL, async ({ request }) => {
        saved = await request.json();
        return HttpResponse.json(languagePreference({ language: "en-US" }));
      }),
    );
    renderChooser("en-US");

    await user.click(await screen.findByRole("button", { name: "Save" }));

    expect(await screen.findByText("chosen: en-US")).toBeInTheDocument();
    expect(saved).toEqual({ language: "en-US" });
    expect(reload).not.toHaveBeenCalled();
  });

  test("shows a save in every React root on the page", async () => {
    const user = userEvent.setup();
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference())),
      http.put(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference({ language: "en-US" }))),
    );
    const appBar = renderChooser("en-US");
    const profile = renderChooser("en-US");
    expect(await within(profile.container).findByText("chosen: automatic")).toBeInTheDocument();

    await user.click(await within(appBar.container).findByRole("button", { name: "Save" }));

    expect(await within(profile.container).findByText("chosen: en-US")).toBeInTheDocument();
  });

  test("a read that started before a save in another root does not bring back the old choice", async () => {
    const user = userEvent.setup();
    let holdReads = false;
    let releaseReads = () => {};
    const heldReads = new Promise<void>((resolve) => {
      releaseReads = resolve;
    });
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, async () => {
        if (holdReads) await heldReads;
        return HttpResponse.json(languagePreference());
      }),
      http.put(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference({ language: "en-US" }))),
    );
    const appBar = renderChooser("en-US");
    const profileClient = newQueryClient();
    const profile = renderChooser("en-US", profileClient);
    expect(await within(profile.container).findByText("chosen: automatic")).toBeInTheDocument();
    holdReads = true;
    void profileClient.refetchQueries({ queryKey: getGetMyLanguagePreferenceQueryKey() });
    await vi.waitFor(() => expect(profileClient.isFetching()).toBe(1));

    await user.click(within(appBar.container).getByRole("button", { name: "Save" }));
    expect(await within(profile.container).findByText("chosen: en-US")).toBeInTheDocument();
    releaseReads();

    await vi.waitFor(() => expect(profileClient.isFetching()).toBe(0));
    expect(profileClient.getQueryData(getGetMyLanguagePreferenceQueryKey())).toMatchObject({ language: "en-US" });
    expect(within(profile.container).getByText("chosen: en-US")).toBeInTheDocument();
  });

  test("offers no choice in any React root while a save is pending", async () => {
    const user = userEvent.setup();
    let saves = 0;
    let releaseSave = () => {};
    const heldSave = new Promise<void>((resolve) => {
      releaseSave = resolve;
    });
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => HttpResponse.json(languagePreference())),
      http.put(LANGUAGE_PREFERENCE_URL, async () => {
        saves += 1;
        await heldSave;
        return HttpResponse.json(languagePreference({ language: "en-US" }));
      }),
    );
    const appBar = renderChooser("en-US");
    const profile = renderChooser("en-US");
    const profileSave = await within(profile.container).findByRole("button", { name: "Save" });

    await user.click(await within(appBar.container).findByRole("button", { name: "Save" }));

    await vi.waitFor(() => expect(profileSave).toBeDisabled());
    expect(within(appBar.container).getByRole("button", { name: "Save" })).toBeDisabled();
    releaseSave();
    await vi.waitFor(() => expect(profileSave).toBeEnabled());
    expect(saves).toBe(1);
  });

  test("saves Automatic as null", async () => {
    const user = userEvent.setup();
    let saved: unknown;
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () =>
        HttpResponse.json(languagePreference({ language: "fr-CA", effectiveLanguage: "fr-CA" })),
      ),
      http.put(LANGUAGE_PREFERENCE_URL, async ({ request }) => {
        saved = await request.json();
        return HttpResponse.json(languagePreference());
      }),
    );
    renderChooser("automatic");

    await user.click(await screen.findByRole("button", { name: "Save" }));

    await vi.waitFor(() => expect(saved).toEqual({ language: null }));
  });

  test("reports a failed save and reads what is allowed again", async () => {
    const user = userEvent.setup();
    let reads = 0;
    server.use(
      http.get(LANGUAGE_PREFERENCE_URL, () => {
        reads += 1;
        return HttpResponse.json(languagePreference());
      }),
      http.put(LANGUAGE_PREFERENCE_URL, () =>
        HttpResponse.json(
          {
            type: "about:blank",
            status: 403,
            title: "Forbidden",
            detail: "Your system administrator sets the language for everyone.",
            code: "errors.languages.userChoiceDisabled",
          },
          { status: 403, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );
    renderChooser("de-DE");

    await user.click(await screen.findByRole("button", { name: "Save" }));

    expect(await screen.findByRole("alert")).toBeInTheDocument();
    await vi.waitFor(() => expect(reads).toBe(2));
    expect(reload).not.toHaveBeenCalled();
  });
});
