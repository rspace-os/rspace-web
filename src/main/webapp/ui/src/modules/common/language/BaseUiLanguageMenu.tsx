import { Menu as MenuPrimitive } from "@base-ui/react/menu";
import { CheckIcon, ChevronRightIcon, GlobeIcon } from "lucide-react";
import { useTranslation } from "react-i18next";
import type { LanguageMenuSlot } from "@/modules/common/app/AppBar.types";
import { QueryBoundary } from "@/modules/common/queries/QueryBoundary";
import { Alert, AlertDescription, AlertTitle } from "@/modules/common/ui/alert";
import { Button } from "@/modules/common/ui/button";
import { MenuContent, menuItemClassName } from "@/modules/common/ui/menu";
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
import { PrefetchLanguagePreference, useLanguageChoice, useLanguagePreference } from "./useLanguageChoice";

function LanguageSubmenu() {
  const { t } = useTranslation("common");
  const preference = useLanguagePreference();
  const { save, isSaving } = useLanguageChoice();
  if (!canChoose(preference)) return null;
  const inLanguage = pageLanguage();
  const current = currentChoice(preference);
  return (
    <MenuPrimitive.SubmenuRoot>
      <MenuPrimitive.SubmenuTrigger className={menuItemClassName}>
        {t("language.menu.label")}
        <span className="ml-auto text-muted-foreground">
          <NativeName language={findLanguage(preference, preference.effectiveLanguage)} />
        </span>
        <ChevronRightIcon aria-hidden="true" className="size-4 text-muted-foreground" />
      </MenuPrimitive.SubmenuTrigger>
      {/*
       * About eight languages tall, then it scrolls; typing a letter jumps to a language. On a phone neither side of the
       * account menu fits it: it opens below Language, shifted and narrowed to stay on screen, and long names wrap.
       */}
      <MenuContent
        align="start"
        sideOffset={4}
        collisionAvoidance={{ align: "shift" }}
        aria-label={t("language.menu.label")}
        className="max-h-[min(--spacing(76),var(--available-height))] w-max max-w-(--available-width) min-w-60 overflow-y-auto overscroll-contain"
      >
        <MenuPrimitive.RadioGroup
          value={current}
          disabled={isSaving}
          onValueChange={(value) => {
            if (value !== current) save(String(value));
          }}
        >
          <MenuPrimitive.RadioItem value={AUTOMATIC} closeOnClick className={cn(menuItemClassName, "relative pl-8")}>
            <MenuPrimitive.RadioItemIndicator className="absolute left-2 inline-flex">
              <CheckIcon aria-hidden="true" className="size-4" />
            </MenuPrimitive.RadioItemIndicator>
            {t("language.automatic")}
            <span className="ml-auto pl-4 text-right text-muted-foreground">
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
                className={cn(menuItemClassName, "relative pl-8")}
              >
                <MenuPrimitive.RadioItemIndicator className="absolute left-2 inline-flex">
                  <CheckIcon aria-hidden="true" className="size-4" />
                </MenuPrimitive.RadioItemIndicator>
                <NativeName language={language} />
                {otherName ? <span className="ml-auto pl-4 text-right text-muted-foreground">{otherName}</span> : null}
              </MenuPrimitive.RadioItem>
            );
          })}
        </MenuPrimitive.RadioGroup>
      </MenuContent>
    </MenuPrimitive.SubmenuRoot>
  );
}

/** The Language entry for the Base UI account menu. Pass it as `AppBarConfig.languageMenu`. */
export const baseUiLanguageMenu: LanguageMenuSlot = {
  prefetch: <PrefetchLanguagePreference />,
  content: (
    // Nothing while the preference loads or after it fails, so the account menu keeps its other entries.
    <QueryBoundary fallback={null} error={() => null}>
      <LanguageSubmenu />
    </QueryBoundary>
  ),
};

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
