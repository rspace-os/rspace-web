import { describe, expect, test } from "vitest";
import { checkTypedTag } from "../TagValidation";

describe("checkTypedTag", () => {
  test("rejects text containing the escape text used for stored tags", () => {
    expect(checkTypedTag("x__rspactags_forsl__y")).toEqual({ reason: "ReservedText" });
  });

  test("otherwise applies the user input rules", () => {
    expect(checkTypedTag("x/y")).toEqual({ reason: "InvalidChar", char: "/" });
    expect(checkTypedTag("x_y")).toEqual({ reason: "NoIssues" });
  });
});
