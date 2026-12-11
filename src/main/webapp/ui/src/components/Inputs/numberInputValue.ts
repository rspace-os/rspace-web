import { canonicalRuleNumber } from "@/modules/common/field-rules/ruleValues";

/**
 * The HTML floating-point number grammar, as an HTML `pattern`; a number input
 * empties any other value.
 */
export const INPUT_NUMBER_PATTERN = String.raw`-?(?:\d+(?:\.\d+)?|\.\d+)(?:[eE](?:\+|-)?\d+)?`;

const INPUT_NUMBER = new RegExp(`^(?:${INPUT_NUMBER_PATTERN})$`);

/** Whether a number input holds the value rather than emptying it. */
export function isInputNumber(value: string): boolean {
  return INPUT_NUMBER.test(value);
}

/**
 * A stored number spelled as a number input accepts it, or null when it has
 * no such spelling. The API also stores spellings such as `+42` and `42.`,
 * which the input would show as empty; those get their canonical decimal
 * form, read with `decimal.js` rather than a JavaScript number so no digits
 * are lost. Spellings the input accepts are returned unchanged. Spellings
 * that are not numbers to display rules either, such as `0x1F` or `42L`, have
 * none.
 */
export function numberInputValue(stored: string): string | null {
  if (isInputNumber(stored)) return stored;
  const canonical = canonicalRuleNumber(stored);
  return canonical !== null && isInputNumber(canonical) ? canonical : null;
}
