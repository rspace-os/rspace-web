import { Menu as MenuPrimitive } from "@base-ui/react/menu";
import { useQueryClient } from "@tanstack/react-query";
import { CheckIcon, ChevronRightIcon, GlobeIcon } from "lucide-react";
import { useMemo } from "react";
import { useTranslation } from "react-i18next";
import type { LanguageMenuSlot } from "@/modules/common/app/AppBar.types";
import { QueryBoundary } from "@/modules/common/queries/QueryBoundary";
import { Alert, AlertDescription, AlertTitle } from "@/modules/common/ui/alert";
import { Button } from "@/modules/common/ui/button";
import { cn } from "@/modules/common/utils/cn";
import {
  AUTOMATIC,
  canChoose,
  currentChoice,
  findLanguage,
  nameInPageLanguage,
  orderLanguages,
  pageLanguage,
} from "./languageOptions";
import NativeName from "./NativeName";
import { prefetchLanguagePreference, useLanguageChoice, useLanguagePreference } from "./useLanguageChoice";

// Matches modules/common/ui/menu.tsx's item styling; the kit has no submenu or radio item wrappers.
const itemClassName =
  "flex cursor-default items-center gap-2 rounded-sm px-2 py-1.5 text-sm outline-none data-highlighted:bg-muted data-disabled:pointer-events-none data-disabled:opacity-50";

function LanguageSubmenu() {
  const { t } = useTranslation("common");
  const preference = useLanguagePreference();
  const { save, isSaving } = useLanguageChoice();
  if (!canChoose(preference)) return null;
  const inLanguage = pageLanguage();
  const current = currentChoice(preference);
  return (
    <MenuPrimitive.SubmenuRoot>
      <MenuPrimitive.SubmenuTrigger className={itemClassName}>
        {t("language.menu.label")}
        <span className="ml-auto text-muted-foreground">
          <NativeName language={findLanguage(preference, preference.effectiveLanguage)} />
        </span>
        <ChevronRightIcon aria-hidden="true" className="size-4 text-muted-foreground" />
      </MenuPrimitive.SubmenuTrigger>
      <MenuPrimitive.Portal>
        <MenuPrimitive.Positioner sideOffset={4} className="isolate z-50">
          {/* About eight languages tall, then it scrolls; typing a letter jumps to a language. */}
          <MenuPrimitive.Popup
            aria-label={t("language.menu.label")}
            className="max-h-[min(19rem,var(--available-height))] w-max min-w-60 overflow-y-auto overscroll-contain whitespace-nowrap rounded-sm border bg-popover p-1 text-popover-foreground shadow-lg outline-none"
          >
            <MenuPrimitive.RadioGroup
              value={current}
              disabled={isSaving}
              onValueChange={(value) => {
                if (value !== current) save(String(value));
              }}
            >
              <MenuPrimitive.RadioItem value={AUTOMATIC} closeOnClick className={cn(itemClassName, "relative pl-8")}>
                <MenuPrimitive.RadioItemIndicator className="absolute left-2 inline-flex">
                  <CheckIcon aria-hidden="true" className="size-4" />
                </MenuPrimitive.RadioItemIndicator>
                {t("language.automatic")}
                <span className="ml-auto pl-4 text-muted-foreground">
                  <NativeName language={findLanguage(preference, preference.automaticLanguage)} />
                </span>
              </MenuPrimitive.RadioItem>
              {orderLanguages(preference, inLanguage).map((language) => {
                const otherName = nameInPageLanguage(language, inLanguage);
                return (
                  <MenuPrimitive.RadioItem
                    key={language.tag}
                    value={language.tag}
                    label={language.nativeName}
                    closeOnClick
                    className={cn(itemClassName, "relative pl-8")}
                  >
                    <MenuPrimitive.RadioItemIndicator className="absolute left-2 inline-flex">
                      <CheckIcon aria-hidden="true" className="size-4" />
                    </MenuPrimitive.RadioItemIndicator>
                    <NativeName language={language} />
                    {otherName ? <span className="ml-auto pl-4 text-muted-foreground">{otherName}</span> : null}
                  </MenuPrimitive.RadioItem>
                );
              })}
            </MenuPrimitive.RadioGroup>
          </MenuPrimitive.Popup>
        </MenuPrimitive.Positioner>
      </MenuPrimitive.Portal>
    </MenuPrimitive.SubmenuRoot>
  );
}

/** The Language entry for the Base UI account menu. Pass it as `AppBarConfig.languageMenu`. */
export function useBaseUiLanguageMenu(): LanguageMenuSlot {
  const queryClient = useQueryClient();
  return useMemo(
    () => ({
      prefetch: () => prefetchLanguagePreference(queryClient),
      content: (
        // Nothing while the preference loads or after it fails, so the account menu keeps its other entries.
        <QueryBoundary fallback={null} error={() => null}>
          <LanguageSubmenu />
        </QueryBoundary>
      ),
    }),
    [queryClient],
  );
}

/** A failed save, under the Base UI app bar. Not a modal: the page stays usable and as it was. */
export function BaseUiLanguageNotChanged() {
  const { t } = useTranslation("common");
  const { error, dismissError } = useLanguageChoice();
  if (!error) return null;
  return (
    <Alert variant="destructive" className="rounded-none border-x-0 border-t-0">
      <GlobeIcon aria-hidden="true" />
      <AlertTitle>{t("language.notChanged.title")}</AlertTitle>
      <AlertDescription>
        <p>{t("language.notChanged.fromMenu", { reason: error.message })}</p>
        <Button size="sm" variant="outline" className="mt-2" onClick={dismissError}>
          {t("actions.dismiss")}
        </Button>
      </AlertDescription>
    </Alert>
  );
}
