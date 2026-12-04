import Decimal from "decimal.js";

/**
 * Whether a value is one the server can store exactly. Quantities and temperatures persist in
 * DECIMAL(19,3) columns, so the server rejects anything finer than three decimal places rather than
 * round it to a different value.
 */
export function amountIsStorable(value: number): boolean {
  return Number.isFinite(value) && new Decimal(value).decimalPlaces() <= 3;
}
