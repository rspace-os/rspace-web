import { canonicalRuleNumber } from "@/modules/common/field-rules/ruleValues";

/** The HTML floating-point number grammar; a number input empties any other value. */
const INPUT_NUMBER = /^-?(?:\d+(?:\.\d+)?|\.\d+)(?:[eE][+-]?\d+)?$/;

/**
 * A stored number spelled as a number input accepts it, or null when it has
 * no such spelling. The API also stores spellings such as `+42` and `42.`,
 * which the input would show as empty; those get their canonical decimal
 * form, read with `decimal.js` rather than a JavaScript number so no digits
 * are lost. Spellings the input accepts are returned unchanged.
 */
export function numberInputValue(stored: string): string | null {
  if (INPUT_NUMBER.test(stored)) return stored;
  const canonical = canonicalRuleNumber(stored);
  return canonical !== null && INPUT_NUMBER.test(canonical) ? canonical : null;
}
