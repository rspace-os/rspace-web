import CheckIcon from "@mui/icons-material/Check";
import TranslateIcon from "@mui/icons-material/Translate";
import Alert from "@mui/material/Alert";
import AlertTitle from "@mui/material/AlertTitle";
import Button from "@mui/material/Button";
import ListItemIcon from "@mui/material/ListItemIcon";
import ListItemText from "@mui/material/ListItemText";
import Menu from "@mui/material/Menu";
import MenuItem from "@mui/material/MenuItem";
import { useQueryClient } from "@tanstack/react-query";
import { type KeyboardEvent, type ReactNode, useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import AccentMenuItem from "@/components/AccentMenuItem";
import type { MuiLanguageMenuSlot } from "@/components/AppBar";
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
import QuietBoundary from "./QuietBoundary";
import {
  LanguageChoiceProvider,
  prefetchLanguagePreference,
  useLanguageChoice,
  useLanguagePreference,
} from "./useLanguageChoice";

function LanguageMenuItem({ closeAccountMenu }: { closeAccountMenu: () => void }) {
  const { t } = useTranslation("common");
  const preference = useLanguagePreference();
  const { save, isSaving } = useLanguageChoice();
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [layer, setLayer] = useState<HTMLLIElement | null>(null);
  if (!canChoose(preference)) return null;
  const inLanguage = pageLanguage();
  const current = currentChoice(preference);
  const options = [
    {
      value: AUTOMATIC,
      label: t("language.automatic"),
      detail: <NativeName language={findLanguage(preference, preference.automaticLanguage)} />,
    },
    ...orderLanguages(preference, inLanguage).map((language) => ({
      value: language.tag,
      label: <NativeName language={language} />,
      detail: nameInPageLanguage(language, inLanguage),
    })),
  ];
  const choose = (value: string) => {
    setAnchor(null);
    closeAccountMenu();
    if (value !== current) save(value);
  };
  return (
    <>
      <AccentMenuItem
        title={t("language.menu.label")}
        subheader={<NativeName language={findLanguage(preference, preference.effectiveLanguage)} />}
        avatar={<TranslateIcon />}
        compact
        aria-haspopup="menu"
        aria-expanded={Boolean(anchor)}
        onClick={(event) => setAnchor(event.currentTarget)}
        onKeyDown={(event) => {
          if (event.key === "ArrowRight") setAnchor(event.currentTarget);
        }}
      />
      {/*
       * MUI hides everything in a modal's container but the modal from assistive technology. Mounted inside the
       * account menu, the submenu leaves that menu, and the Language entry it expands, readable. The account menu
       * already locks the page's scroll.
       */}
      <li role="none" ref={setLayer} />
      <Menu
        container={layer}
        disableScrollLock
        anchorEl={anchor}
        open={Boolean(anchor && layer)}
        onClose={() => setAnchor(null)}
        anchorOrigin={{ vertical: "top", horizontal: "left" }}
        transformOrigin={{ vertical: "top", horizontal: "right" }}
        slotProps={{
          list: {
            "aria-label": t("language.menu.label"),
            // Back to the Language entry, with the account menu still open; the submenu restores focus as it closes.
            onKeyDown: (event: KeyboardEvent<HTMLUListElement>) => {
              if (event.key === "ArrowLeft") {
                event.preventDefault();
                event.stopPropagation();
                setAnchor(null);
              }
            },
          },
          // About eight languages tall, then it scrolls; typing a letter jumps to a language.
          paper: { sx: { maxHeight: "min(344px, calc(100vh - 96px))" } },
        }}
      >
        {options.map((option) => (
          // The selected item takes focus when the menu opens, which scrolls it into view.
          <MenuItem
            key={option.value}
            role="menuitemradio"
            aria-checked={option.value === current}
            selected={option.value === current}
            disabled={isSaving}
            onClick={() => choose(option.value)}
          >
            <ListItemIcon>{option.value === current ? <CheckIcon fontSize="small" /> : null}</ListItemIcon>
            <ListItemText>{option.label}</ListItemText>
            {option.detail ? (
              <ListItemText sx={{ ml: 3, textAlign: "right", color: "text.secondary" }}>{option.detail}</ListItemText>
            ) : null}
          </MenuItem>
        ))}
      </Menu>
    </>
  );
}

/** The Language entry for the MUI account menu. Pass it as the app bar's `languageMenu`. */
export function useMuiLanguageMenu(): MuiLanguageMenuSlot {
  const queryClient = useQueryClient();
  return useMemo(
    () => ({
      prefetch: () => prefetchLanguagePreference(queryClient),
      render: (closeAccountMenu) => (
        <QuietBoundary>
          <LanguageMenuItem closeAccountMenu={closeAccountMenu} />
        </QuietBoundary>
      ),
    }),
    [queryClient],
  );
}

/** A failed save, under the MUI app bar. Not a modal: the page stays usable and as it was. */
export function MuiLanguageNotChanged() {
  const { t } = useTranslation("common");
  const { error, dismissError } = useLanguageChoice();
  if (!error) return null;
  return (
    <Alert
      severity="error"
      sx={{ borderRadius: 0 }}
      action={
        <Button color="inherit" size="small" onClick={dismissError}>
          {t("actions.dismiss")}
        </Button>
      }
    >
      <AlertTitle>{t("language.notChanged.title")}</AlertTitle>
      {t("language.notChanged.fromMenu", { reason: error.message })}
    </Alert>
  );
}

/**
 * Gives an MUI page app bar its Language entry, with the save-failure alert under it. Render the app bar from the
 * function child.
 */
export function MuiLanguageChoice({ children }: { children: (languageMenu: MuiLanguageMenuSlot) => ReactNode }) {
  const languageMenu = useMuiLanguageMenu();
  return (
    <LanguageChoiceProvider>
      {children(languageMenu)}
      <MuiLanguageNotChanged />
    </LanguageChoiceProvider>
  );
}
