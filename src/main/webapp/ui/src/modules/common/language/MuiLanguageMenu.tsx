import CheckIcon from "@mui/icons-material/Check";
import TranslateIcon from "@mui/icons-material/Translate";
import Alert from "@mui/material/Alert";
import AlertTitle from "@mui/material/AlertTitle";
import Button from "@mui/material/Button";
import ClickAwayListener from "@mui/material/ClickAwayListener";
import ListItemIcon from "@mui/material/ListItemIcon";
import ListItemText from "@mui/material/ListItemText";
import MenuItem from "@mui/material/MenuItem";
import MenuList from "@mui/material/MenuList";
import Paper, { paperClasses } from "@mui/material/Paper";
import Popper from "@mui/material/Popper";
import { useQueryClient } from "@tanstack/react-query";
import { type KeyboardEvent, type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import AccentMenuItem from "@/components/AccentMenuItem";
import type { MuiLanguageMenuSlot } from "@/components/AppBar";
import { QueryBoundary } from "@/modules/common/queries/QueryBoundary";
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
  const popper = useRef<{ update: () => unknown } | null>(null);
  const accountMenu = anchor?.closest<HTMLElement>(`.${paperClasses.root}`) ?? null;
  useEffect(() => {
    // Opened while the account menu still grows, the submenu was placed against its transform; place it again.
    const place = () => popper.current?.update();
    accountMenu?.addEventListener("transitionend", place);
    return () => accountMenu?.removeEventListener("transitionend", place);
  }, [accountMenu]);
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
  // Back to the Language entry, with the account menu still open.
  const backToEntry = () => {
    anchor?.focus();
    setAnchor(null);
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
       * Not a modal: a modal would hide the account menu from assistive technology, or, mounted in its list, put focus
       * guards among its items. The account menu's paper holds the submenu, after its list, so the account menu's
       * focus trap lets focus in; fixed positioning keeps the paper from clipping it.
       */}
      <Popper
        open={Boolean(anchor)}
        anchorEl={anchor}
        container={accountMenu}
        popperRef={(instance) => {
          popper.current = instance;
        }}
        placement="left-start"
        popperOptions={{ strategy: "fixed" }}
        // On a phone neither side of the account menu fits it: keep it on screen, over the account menu.
        modifiers={[{ name: "preventOverflow", options: { altAxis: true, tether: false, padding: 8 } }]}
        role="presentation"
        sx={(theme) => ({ zIndex: theme.zIndex.modal })}
      >
        <ClickAwayListener onClickAway={() => setAnchor(null)}>
          <Paper
            elevation={8}
            // About eight languages tall, then it scrolls; typing a letter jumps to a language.
            sx={{ maxHeight: "min(344px, calc(100vh - 96px))", maxWidth: "calc(100vw - 16px)", overflowY: "auto" }}
            onKeyDown={(event: KeyboardEvent<HTMLDivElement>) => {
              if (event.key === "Tab") {
                // Left to reach the account menu, which closes on Tab, so one press leaves both menus.
                setAnchor(null);
                return;
              }
              // The account menu would otherwise act on these keys too: they reach it through the React tree.
              event.stopPropagation();
              if (["ArrowLeft", "Escape"].includes(event.key)) {
                event.preventDefault();
                backToEntry();
              }
            }}
          >
            {/* The selected item takes focus when the menu opens, which scrolls it into view. */}
            <MenuList autoFocusItem aria-label={t("language.menu.label")}>
              {options.map((option) => (
                <MenuItem
                  key={option.value}
                  role="menuitemradio"
                  aria-checked={option.value === current}
                  selected={option.value === current}
                  disabled={isSaving}
                  onClick={() => choose(option.value)}
                  // Wraps rather than running past the edge of a narrow screen.
                  sx={{ whiteSpace: "normal" }}
                >
                  <ListItemIcon>{option.value === current ? <CheckIcon fontSize="small" /> : null}</ListItemIcon>
                  <ListItemText>{option.label}</ListItemText>
                  {option.detail ? (
                    <ListItemText sx={{ ml: 3, textAlign: "right", color: "text.secondary" }}>
                      {option.detail}
                    </ListItemText>
                  ) : null}
                </MenuItem>
              ))}
            </MenuList>
          </Paper>
        </ClickAwayListener>
      </Popper>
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
        // Nothing while the preference loads or after it fails, so the account menu keeps its other entries.
        <QueryBoundary fallback={null} error={() => null}>
          <LanguageMenuItem closeAccountMenu={closeAccountMenu} />
        </QueryBoundary>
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
