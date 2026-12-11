/* ================
 * Validating a Tag
 *
 * The user should be prevented from selecting a given tag for various
 * reasons, whether they be choosing a tag from the options provided by the
 * API or typing in a new one of their own. This module encapsulates this
 * logic in one place to ensure that these rules are always correctly enforced.
 * ================
 */

import i18n from "@/modules/common/i18n";
import type { Tag } from "../../stores/definitions/Tag";
import { lift2 } from "../../util/optional";

/**
 * The max length of an individual tag. Chosen rather arbitrarily based on the
 * typically length of tags from the ontology file used for testing.
 */
export const MAX_LENGTH = 200;

const MIN_LENGTH = 2;

type TagValidation =
  | { reason: "NoIssues" }
  | { reason: "OntologiesAreEnforced" }
  | {
      reason: "NoIssuesWithSourceInformation";
      version: string;
      filename: string;
    }
  | { reason: "AlreadySelected" }
  | { reason: "InvalidChar"; char: string }
  | { reason: "ReservedText"; text: string }
  | {
      reason: "InvalidWhitespace";
      detail: "Prefix" | "Suffix" | "Consecutive";
    }
  | {
      reason: "TooLong";
    }
  | {
      reason: "TooShort";
    };

const forbiddenCharacters = new Set("<>\\".split(""));

/**
 * Given a Tag, which is to say a simple string, there are some validations
 * that can be performed on it alone.
 */
export const checkTagString = (tag: string): TagValidation => {
  if (tag.length > MAX_LENGTH) return { reason: "TooLong" };
  if (tag.length < MIN_LENGTH) return { reason: "TooShort" };
  for (const char of tag.split("")) {
    if (forbiddenCharacters.has(char))
      return {
        reason: "InvalidChar",
        char,
      };
  }
  if (tag.startsWith(" ")) return { reason: "InvalidWhitespace", detail: "Prefix" };
  if (tag.endsWith(" ")) return { reason: "InvalidWhitespace", detail: "Suffix" };
  if (/ {2}/.test(tag)) return { reason: "InvalidWhitespace", detail: "Consecutive" };
  return { reason: "NoIssues" };
};

/**
 * In addition to the restrictions above, a tag entered by the user also has
 * some additional checks
 */
export const checkUserInputString = (tag: string): TagValidation => {
  if (tag.includes("/"))
    return {
      reason: "InvalidChar",
      char: tag[tag.indexOf("/")],
    };
  if (tag.includes(","))
    return {
      reason: "InvalidChar",
      char: tag[tag.indexOf(",")],
    };
  return checkTagString(tag);
};

/**
 * The tokens the server stores in place of "/" and "," in tags. A typed tag
 * containing one would be saved as-is but read back as a different tag. Typed
 * tags cannot contain "/" or ",", so other text around these tokens is safe.
 */
const ESCAPE_TOKENS = ["__rspactags_forsl__", "__rspactags_comma__"];

/**
 * A tag typed into any TagsCombobox in components/Tags (the Workspace tag
 * dialog, Inventory tag fields and Inventory search), which is encoded on save,
 * must also not contain the text used for that encoding.
 */
export const checkTypedTag = (tag: string): TagValidation => {
  const token = ESCAPE_TOKENS.find((t) => tag.includes(t));
  if (token) return { reason: "ReservedText", text: token };
  return checkUserInputString(tag);
};

type InternalTag = Tag & {
  selected: boolean;
};
/**
 * Internal to the components for rendering the means with which a user may
 * choose a tag, additional state is used to richly render these tags. This
 * additional state gives us additional information with which to validate
 * that a tag can be chosen.
 */
export const checkInternalTag = (
  tag: InternalTag,
  { enforceOntologies }: { enforceOntologies: boolean },
): TagValidation => {
  const checkedName = checkTagString(tag.value);
  if (checkedName.reason !== "NoIssues") return checkedName;
  if (tag.selected) return { reason: "AlreadySelected" };
  return lift2(
    (version, filename) => ({
      reason: "NoIssuesWithSourceInformation" as const,
      version,
      filename,
    }),
    tag.version,
    tag.vocabulary,
  ).orElse(enforceOntologies ? { reason: "OntologiesAreEnforced" } : { reason: "NoIssues" });
};

/* =======================
 * Using the TagValidation
 *
 * Once a tag has been validated, there are a number of changes to the UI that
 * may be desirable. These functions expose tweaks to the UI that can be made
 * to help a user understand that and why a tag is not allowed.
 * =======================
 */

/**
 * For disabling a tab based on the validation of a tag.
 */
export const isAllowed = (tagValidation: TagValidation): boolean => {
  return tagValidation.reason === "NoIssues" || tagValidation.reason === "NoIssuesWithSourceInformation";
};

/**
 * For explaining why a tag is not allowed.
 */
export const helpText = (tagValidation: TagValidation): string | null => {
  if (tagValidation.reason === "NoIssues") return null;
  if (tagValidation.reason === "OntologiesAreEnforced") return i18n.t("tags.validation.notFromOntology");
  if (tagValidation.reason === "NoIssuesWithSourceInformation")
    return i18n.t("tags.validation.fromSource", {
      filename: tagValidation.filename,
      version: tagValidation.version,
    });
  if (tagValidation.reason === "TooLong") return i18n.t("tags.validation.tooLong", { maxLength: MAX_LENGTH });
  if (tagValidation.reason === "TooShort") return i18n.t("tags.validation.tooShort", { minLength: MIN_LENGTH });
  if (tagValidation.reason === "AlreadySelected") return i18n.t("tags.validation.alreadySelected");
  if (tagValidation.reason === "InvalidChar")
    return i18n.t("tags.validation.invalidChar", { char: tagValidation.char });
  if (tagValidation.reason === "ReservedText")
    return i18n.t("tags.validation.reservedText", { text: tagValidation.text });
  if (tagValidation.reason === "InvalidWhitespace") {
    if (tagValidation.detail === "Prefix") return i18n.t("tags.validation.whitespacePrefix");
    if (tagValidation.detail === "Suffix") return i18n.t("tags.validation.whitespaceSuffix");
    if (tagValidation.detail === "Consecutive") return i18n.t("tags.validation.whitespaceConsecutive");
  }
  throw new Error("impossible");
};

/**
 * The secondary lines of a suggestion: why it cannot be chosen, if it cannot,
 * and the vocabulary and version it comes from, if it has them. The source is
 * shown even when the suggestion is disabled, so that suggestions with the same
 * label can still be told apart.
 */
export const suggestionHelpText = (
  tag: InternalTag,
  { enforceOntologies }: { enforceOntologies: boolean },
): Array<string> => {
  const validationText = helpText(checkInternalTag(tag, { enforceOntologies }));
  const sourceText = lift2(
    (version, filename) => i18n.t("tags.validation.fromSource", { filename, version }),
    tag.version,
    tag.vocabulary,
  ).orElse(null);
  return [...new Set([validationText, sourceText])].filter((text): text is string => text !== null);
};
