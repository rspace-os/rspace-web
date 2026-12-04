import Decimal from "decimal.js";

/**
 * Whether a value is one the server can store exactly. Quantities and temperatures persist in
 * DECIMAL(19,3) columns, so the server rejects anything finer than three decimal places rather than
 * round it to a different value.
 */
export function amountIsStorable(value: number): boolean {
  return Number.isFinite(value) && new Decimal(value).decimalPlaces() <= 3;
}

/**
 * A typed number, or NaN while the text has no digit yet ("", "-", "."). Input that already has a
 * digit means what Number makes of it, so "-80." is -80 and "4.0" is 4; a field keeps the text on
 * screen while its parsed value is unchanged, which is what lets "4.0" become "4.05".
 */
export function parseTypedNumber(raw: string): number {
  return /\d/.test(raw) ? Number(raw) : Number.NaN;
}
