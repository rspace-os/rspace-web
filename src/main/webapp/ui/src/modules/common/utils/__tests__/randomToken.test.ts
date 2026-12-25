import { afterEach, expect, it, vi } from "vitest";
import { randomToken } from "../randomToken";

afterEach(() => vi.unstubAllGlobals());

it("works without crypto.randomUUID, as on a plain HTTP page", () => {
  vi.stubGlobal("crypto", { getRandomValues: crypto.getRandomValues.bind(crypto) });
  const token = randomToken();
  expect(token).toMatch(/^[0-9a-f]{32}$/);
  expect(randomToken()).not.toBe(token);
});
