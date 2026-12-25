/**
 * 128 random bits as hex, for idempotency keys and other one-off markers. `crypto.randomUUID` exists only on HTTPS and
 * localhost, and RSpace can also be served over plain HTTP.
 */
export function randomToken(): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, "0")).join("");
}
