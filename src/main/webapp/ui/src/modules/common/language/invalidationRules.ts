import type { CrossResourceInvalidationRule } from "@/modules/common/api/v2/crossResourceInvalidation";

export const languageInvalidationRules: readonly CrossResourceInvalidationRule[] = [
  {
    onMutations: ["replaceMyLanguagePreference"],
    invalidates: [{ query: "getMyLanguagePreference" }],
  },
  {
    // The settings decide which languages a person may choose and what Automatic resolves to.
    onMutations: ["patchAdminLanguageSettings"],
    invalidates: [{ query: "getAdminLanguageSettings" }, { query: "getMyLanguagePreference" }],
  },
  {
    onMutations: ["resetAllLanguagePreferences"],
    invalidates: [{ query: "getMyLanguagePreference" }],
  },
];
