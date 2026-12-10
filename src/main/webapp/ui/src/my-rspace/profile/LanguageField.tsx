import Autocomplete from "@mui/material/Autocomplete";
import Box from "@mui/material/Box";
import MenuItem from "@mui/material/MenuItem";
import TextField from "@mui/material/TextField";
import { useId } from "react";
import { useTranslation } from "react-i18next";
import type { LanguageOption } from "@/modules/common/api/v2/generated/models/languageOption";
import type { LanguagePreference } from "@/modules/common/api/v2/generated/models/languagePreference";
import {
  AUTOMATIC,
  currentChoice,
  findLanguage,
  matchesLanguage,
  nameInPageLanguage,
  orderLanguages,
  pageLanguage,
  SHORT_LIST_LIMIT,
} from "@/modules/common/language/languageOptions";
import NativeName from "@/modules/common/language/NativeName";
import { useLanguageChoice, useLanguagePreference } from "@/modules/common/language/useLanguageChoice";

type SearchOption = { value: string; language: LanguageOption | null };

function LanguageSearch({ preference, id }: { preference: LanguagePreference; id: string }) {
  const { t } = useTranslation("common");
  const { save, isSaving } = useLanguageChoice();
  const inLanguage = pageLanguage();
  const automatic: SearchOption = { value: AUTOMATIC, language: null };
  const options: SearchOption[] = [
    automatic,
    ...orderLanguages(preference, inLanguage).map((language) => ({ value: language.tag, language })),
  ];
  const current = currentChoice(preference);
  const label = (option: SearchOption) =>
    option.language?.nativeName ??
    t("language.automaticWithLanguage", {
      language: findLanguage(preference, preference.automaticLanguage).nativeName,
    });
  return (
    <Autocomplete
      id={id}
      options={options}
      value={options.find((option) => option.value === current) ?? automatic}
      getOptionLabel={label}
      isOptionEqualToValue={(option, value) => option.value === value.value}
      filterOptions={(all, { inputValue }) =>
        all.filter((option) =>
          option.language
            ? matchesLanguage(option.language, inputValue, inLanguage)
            : label(option).toLocaleLowerCase().includes(inputValue.trim().toLocaleLowerCase()),
        )
      }
      renderOption={({ key, ...props }, option) => {
        const otherName = option.language ? nameInPageLanguage(option.language, inLanguage) : null;
        return (
          <li key={key} {...props}>
            {option.language ? <NativeName language={option.language} /> : label(option)}
            {otherName ? (
              <Box component="span" sx={{ ml: "auto", pl: 2, color: "text.secondary" }}>
                {otherName}
              </Box>
            ) : null}
          </li>
        );
      }}
      disableClearable
      autoHighlight
      openOnFocus
      disabled={isSaving}
      onChange={(_event, option) => {
        if (option.value !== current) save(option.value);
      }}
      renderInput={(params) => <TextField {...params} label={t("language.menu.label")} size="small" />}
    />
  );
}

/**
 * A short list. Not a native select: Chromium fires `change` for each arrow key on a closed one, which would save and
 * reload on the way to the person's choice; this one opens its menu on arrow keys and saves only what is picked.
 */
function LanguageSelect({ preference, id }: { preference: LanguagePreference; id: string }) {
  const { t } = useTranslation("common");
  const { save, isSaving } = useLanguageChoice();
  const inLanguage = pageLanguage();
  const current = currentChoice(preference);
  return (
    <TextField
      id={id}
      select
      label={t("language.menu.label")}
      size="small"
      fullWidth
      value={current}
      disabled={isSaving}
      onChange={(event) => {
        if (event.target.value !== current) save(event.target.value);
      }}
    >
      <MenuItem value={AUTOMATIC}>
        {t("language.automaticWithLanguage", {
          language: findLanguage(preference, preference.automaticLanguage).nativeName,
        })}
      </MenuItem>
      {orderLanguages(preference, inLanguage).map((language) => (
        <MenuItem key={language.tag} value={language.tag}>
          <NativeName language={language} />
        </MenuItem>
      ))}
    </TextField>
  );
}

/** Plain text when the sysadmin sets one language for everyone, else a select, or a search for a long list. */
function LanguageControl({ preference, id }: { preference: LanguagePreference; id: string }) {
  const { t } = useTranslation("common");
  if (!preference.userChoiceEnabled) {
    return (
      <p className="form-control-static">
        <strong>{t("language.setForEveryoneLabel")}</strong>{" "}
        <NativeName language={findLanguage(preference, preference.effectiveLanguage)} />
      </p>
    );
  }
  if (preference.available.length > SHORT_LIST_LIMIT) return <LanguageSearch preference={preference} id={id} />;
  return <LanguageSelect preference={preference} id={id} />;
}

/**
 * The Language field on the person's own My Profile page. Hidden when only one language is enabled; plain text when
 * the sysadmin sets one language for everyone.
 */
export default function LanguageField() {
  const { t } = useTranslation("common");
  const preference = useLanguagePreference();
  const { error } = useLanguageChoice();
  const id = useId();
  if (preference.available.length < 2) return null;
  return (
    <Box className="profileGreyBlocks form-group" sx={{ maxWidth: "sm" }}>
      <LanguageControl preference={preference} id={id} />
      {error ? (
        <div className="alert alert-danger" role="alert">
          {t("language.notChanged.fromField", { reason: error.message })}
        </div>
      ) : null}
    </Box>
  );
}
