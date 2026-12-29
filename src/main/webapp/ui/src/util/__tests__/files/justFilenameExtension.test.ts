import { describe, expect, test } from "vitest";

import { justFilenameExtension } from "../../files";

describe("justFilenameExtension", () => {
  test('justFilenameExtension("testing.txt") === "txt"', () => {
    expect(justFilenameExtension("testing.txt")).toBe("txt");
  });
  /*
   * Beware: it's just a dumb regex
   */
  test('justFilenameExtension("testing") === "testing"', () => {
    expect(justFilenameExtension("testing")).toBe("testing");
  });
});
