import { useIsMutating, usePrefetchQuery, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createContext, type ReactNode, useContext } from "react";
import {
  getGetMyLanguagePreferenceQueryKey,
  getGetMyLanguagePreferenceSuspenseQueryOptions,
  getReplaceMyLanguagePreferenceMutationKey,
  useReplaceMyLanguagePreference,
} from "@/modules/common/api/v2/generated/users/users";
import { AUTOMATIC, needsReload, pageLanguage } from "./languageOptions";

export type LanguageChoice = {
  /**
   * Saves a language tag, or {@link AUTOMATIC}, then reloads when the page's language would change. Does nothing while
   * a save is pending anywhere on the page.
   */
  save: (choice: string) => void;
  /** Whether a save is pending anywhere that shares this query client; offer no choice until it settles. */
  isSaving: boolean;
  /** The last save's failure; the page stays as it was. */
  error: Error | null;
  dismissError: () => void;
};

const LanguageChoiceContext = createContext<LanguageChoice | null>(null);

/**
 * A save writes the saved preference into the cache, and a failed save reads it again. Opening a
 * menu reuses the page's prefetch within this window; after it, the menu shows the cached choice and reads it again,
 * so a tab left open picks up a choice saved in another tab.
 */
const STALE_TIME = 60_000;

/** The prefetch has no observer until a menu opens; keep it for the page's lifetime rather than the 5-minute default. */
const GC_TIME = Number.POSITIVE_INFINITY;

const languagePreferenceQuery = () =>
  getGetMyLanguagePreferenceSuspenseQueryOptions({ query: { staleTime: STALE_TIME, gcTime: GC_TIME } });

/**
 * Starts loading the preference, once per page, so a language entry is ready before its menu opens. Render it only
 * for a signed-in person: the request mints a token, and a refused token sends the page to the login page.
 */
export function PrefetchLanguagePreference() {
  usePrefetchQuery(languagePreferenceQuery());
  return null;
}

/** The signed-in person's language preference; suspends while it loads. */
export function useLanguagePreference() {
  return useSuspenseQuery(languagePreferenceQuery()).data;
}

/**
 * Holds the save for everything under it (a menu and the alert under its app bar), so a failure outlives the menu
 * that caused it. Each React root that offers the choice has its own provider; roots on one page share the page's
 * query client, so a save in one shows in the others and blocks their choices while it is pending.
 */
export function LanguageChoiceProvider({
  children,
  reload = () => window.location.reload(),
}: {
  children: ReactNode;
  /**
   * Reloads the page so it renders in the saved language. Editors that hold unsaved work ask first through
   * `beforeunload`; if the person stays, the page keeps its language until the next full page load.
   */
  reload?: () => void;
}) {
  const queryClient = useQueryClient();
  const queryKey = getGetMyLanguagePreferenceQueryKey();
  const mutationKey = getReplaceMyLanguagePreferenceMutationKey();
  const isSaving = useIsMutating({ mutationKey }) > 0;
  const { mutate, reset, error } = useReplaceMyLanguagePreference({
    skipInvalidation: true,
    mutation: {
      onSuccess: async (saved) => {
        // A read that started before the save would otherwise land after it and show the old choice.
        await queryClient.cancelQueries({ queryKey });
        // Shown also if the person stays on the page at an unsaved-work prompt.
        queryClient.setQueryData(queryKey, saved);
        if (needsReload(saved.effectiveLanguage, pageLanguage())) reload();
      },
      // The sysadmin may have changed what is allowed since the page loaded.
      onError: () => void queryClient.invalidateQueries({ queryKey }),
    },
  });
  const choice: LanguageChoice = {
    save: (value) => {
      // Read at call time: a second click can land before the pending state renders.
      if (queryClient.isMutating({ mutationKey }) > 0) return;
      reset();
      mutate({ data: { language: value === AUTOMATIC ? null : value } });
    },
    isSaving,
    error: error instanceof Error ? error : null,
    dismissError: reset,
  };
  return <LanguageChoiceContext.Provider value={choice}>{children}</LanguageChoiceContext.Provider>;
}

export function useLanguageChoice(): LanguageChoice {
  const choice = useContext(LanguageChoiceContext);
  if (!choice) throw new Error("useLanguageChoice must be used inside LanguageChoiceProvider");
  return choice;
}
