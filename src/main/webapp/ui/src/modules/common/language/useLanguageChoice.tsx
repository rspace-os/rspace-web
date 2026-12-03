import { usePrefetchQuery, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createContext, type ReactNode, useContext, useEffect, useState } from "react";
import type { LanguagePreference } from "@/modules/common/api/v2/generated/models/languagePreference";
import {
  getGetMyLanguagePreferenceQueryKey,
  getGetMyLanguagePreferenceSuspenseQueryOptions,
  useReplaceMyLanguagePreference,
} from "@/modules/common/api/v2/generated/users/users";
import { AUTOMATIC, needsReload, pageLanguage } from "./languageOptions";

export type LanguageChoice = {
  /**
   * Saves a language tag, or {@link AUTOMATIC}, then reloads when the page's language would change. Does nothing while
   * a save is pending anywhere on the page.
   */
  save: (choice: string) => void;
  /** Whether a save is pending in any React root on the page; offer no choice until it settles. */
  isSaving: boolean;
  /** The last save's failure; the page stays as it was. */
  error: Error | null;
  dismissError: () => void;
};

const LanguageChoiceContext = createContext<LanguageChoice | null>(null);

/** Tells every provider on the page, in any React root, that the preference was saved. */
const SAVED_EVENT = "rspace:language-preference-saved";

/** Tells every provider on the page whether a save is pending, so two saves never overlap. */
const SAVING_EVENT = "rspace:language-preference-saving";

const announceSaving = (saving: boolean) =>
  window.dispatchEvent(new CustomEvent<boolean>(SAVING_EVENT, { detail: saving }));

/**
 * A save, in any React root, writes the saved preference into the cache, and a failed save reads it again. Opening a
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
 * that caused it. Each React root that offers the choice has its own provider.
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
  // Listens for saves in other React roots, each with its own query client (My Profile's field and its app bar).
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
  const [savingOnPage, setSavingOnPage] = useState(false);
  // Listens for a save pending in any React root on the page.
  useEffect(() => {
    const track = (event: Event) => {
      if (event instanceof CustomEvent) setSavingOnPage(event.detail === true);
    };
    window.addEventListener(SAVING_EVENT, track);
    return () => window.removeEventListener(SAVING_EVENT, track);
  }, []);
  const { mutate, reset, isPending, error } = useReplaceMyLanguagePreference({
    skipInvalidation: true,
    mutation: {
      onMutate: () => announceSaving(true),
      onSettled: () => announceSaving(false),
      onSuccess: (saved) => {
        // Every root shows the saved choice, also if the person stays on the page at an unsaved-work prompt.
        window.dispatchEvent(new CustomEvent<LanguagePreference>(SAVED_EVENT, { detail: saved }));
        if (needsReload(saved.effectiveLanguage, pageLanguage())) reload();
      },
      // The sysadmin may have changed what is allowed since the page loaded.
      onError: () => void queryClient.invalidateQueries({ queryKey }),
    },
  });
  const choice: LanguageChoice = {
    save: (value) => {
      if (isPending || savingOnPage) return;
      reset();
      mutate({ data: { language: value === AUTOMATIC ? null : value } });
    },
    isSaving: isPending || savingOnPage,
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
