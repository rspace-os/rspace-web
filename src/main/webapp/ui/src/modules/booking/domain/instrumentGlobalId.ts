const MAX_INSTRUMENT_ID = 9223372036854775807n;
const TYPED_INSTRUMENT_GLOBAL_ID = /^IN(\d+)$/i;
const INSTRUMENT_GLOBAL_ID = /^IN(\d+)$/;

function validInstrumentId(digits: string): boolean {
  const id = BigInt(digits);
  return id > 0n && id <= MAX_INSTRUMENT_ID;
}

/**
 * The canonical `IN<n>` form of an instrument global ID typed by a user or read from a URL: surrounding whitespace and
 * the prefix's case are ignored. Null unless the ID is positive and fits the backend's `long`.
 */
export function normaliseInstrumentGlobalId(input: string): string | null {
  const match = TYPED_INSTRUMENT_GLOBAL_ID.exec(input.trim());
  return match && validInstrumentId(match[1]) ? `IN${BigInt(match[1])}` : null;
}

/** Whether a stored or wire value is exactly an instrument global ID with a positive ID that fits the backend's `long`. */
export function isInstrumentGlobalId(value: unknown): value is string {
  if (typeof value !== "string") return false;
  const match = INSTRUMENT_GLOBAL_ID.exec(value);
  return match !== null && validInstrumentId(match[1]);
}
