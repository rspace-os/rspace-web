import { type QueryClient, useQueryClient } from "@tanstack/react-query";
import { createContext, type ReactNode, useContext, useEffect, useMemo } from "react";
import type { LanguagePreference } from "@/modules/common/api/v2/generated/models/languagePreference";
import {
  getGetMyLanguagePreferenceQueryKey,
  getGetMyLanguagePreferenceQueryOptions,
  useGetMyLanguagePreferenceSuspense,
  useReplaceMyLanguagePreference,
} from "@/modules/common/api/v2/generated/users/users";
import { AUTOMATIC, needsReload, pageLanguage } from "./languageOptions";
import { reloadPage } from "./reloadPage";

export type LanguageChoice = {
  /** Saves a language tag, or {@link AUTOMATIC}, then reloads when the page's language would change. */
  save: (choice: string) => void;
  isSaving: boolean;
  /** The last save's failure; the page stays as it was. */
  error: Error | null;
  dismissError: () => void;
};

const LanguageChoiceContext = createContext<LanguageChoice | null>(null);

/** Tells every provider on the page, in any React root, that the preference was saved. */
const SAVED_EVENT = "rspace:language-preference-saved";

/**
 * A save, in any React root, writes the saved preference into the cache, and a failed save reads it again. Opening a
 * menu reuses the page's prefetch within this window; after it, the menu shows the cached choice and reads it again,
 * so a tab left open picks up a choice saved in another tab.
 */
const STALE_TIME = 60_000;

/** The prefetch has no observer until a menu opens; keep it for the page's lifetime rather than the 5-minute default. */
const GC_TIME = Number.POSITIVE_INFINITY;

/**
 * Starts loading the preference, once per page, so a language entry is ready before its menu opens. Call it only for
 * a signed-in person: the request mints a token, and a refused token sends the page to the login page.
 */
export function prefetchLanguagePreference(queryClient: QueryClient): void {
  void queryClient.prefetchQuery({
    ...getGetMyLanguagePreferenceQueryOptions(),
    staleTime: STALE_TIME,
    gcTime: GC_TIME,
  });
}

/** The signed-in person's language preference; suspends while it loads. */
export function useLanguagePreference() {
  return useGetMyLanguagePreferenceSuspense({ query: { staleTime: STALE_TIME, gcTime: GC_TIME } }).data;
}

/**
 * Holds the save for everything under it (a menu and the alert under its app bar), so a failure outlives the menu
 * that caused it. Each React root that offers the choice has its own provider.
 */
export function LanguageChoiceProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const queryKey = getGetMyLanguagePreferenceQueryKey();
  // A page can have several roots, each with its own query client (My Profile's field and its app bar).
  useEffect(() => {
    const show = async (event: Event) => {
      if (!(event instanceof CustomEvent)) return;
      const saved = event.detail as LanguagePreference;
      const key = getGetMyLanguagePreferenceQueryKey();
      // A read that started before the save would otherwise land after it and show the old choice.
      await queryClient.cancelQueries({ queryKey: key });
      queryClient.setQueryData(key, saved);
    };
    window.addEventListener(SAVED_EVENT, show);
    return () => window.removeEventListener(SAVED_EVENT, show);
  }, [queryClient]);
  const { mutate, reset, isPending, error } = useReplaceMyLanguagePreference({
    skipInvalidation: true,
    mutation: {
      onSuccess: (saved) => {
        // Every root shows the saved choice, also if the person stays on the page at an unsaved-work prompt.
        window.dispatchEvent(new CustomEvent<LanguagePreference>(SAVED_EVENT, { detail: saved }));
        if (needsReload(saved.effectiveLanguage, pageLanguage())) reloadPage();
      },
      // The sysadmin may have changed what is allowed since the page loaded.
      onError: () => void queryClient.invalidateQueries({ queryKey }),
    },
  });
  const choice = useMemo(
    (): LanguageChoice => ({
      save: (value) => {
        reset();
        mutate({ data: { language: value === AUTOMATIC ? null : value } });
      },
      isSaving: isPending,
      error: error instanceof Error ? error : null,
      dismissError: reset,
    }),
    [mutate, reset, isPending, error],
  );
  return <LanguageChoiceContext.Provider value={choice}>{children}</LanguageChoiceContext.Provider>;
}

export function useLanguageChoice(): LanguageChoice {
  const choice = useContext(LanguageChoiceContext);
  if (!choice) throw new Error("useLanguageChoice must be used inside LanguageChoiceProvider");
  return choice;
}
