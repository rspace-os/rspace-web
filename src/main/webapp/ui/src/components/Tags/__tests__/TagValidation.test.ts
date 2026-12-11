import { describe, expect, test } from "vitest";
import { checkTypedTag } from "../TagValidation";

describe("checkTypedTag", () => {
  test("rejects text containing a token stored in place of a slash or comma", () => {
    expect(checkTypedTag("x__rspactags_forsl__y")).toEqual({ reason: "ReservedText", text: "__rspactags_forsl__" });
    expect(checkTypedTag("x__rspactags_comma__y")).toEqual({ reason: "ReservedText", text: "__rspactags_comma__" });
  });

  test("accepts other text that merely starts like a token", () => {
    expect(checkTypedTag("batch__rspactags_control")).toEqual({ reason: "NoIssues" });
  });

  test("otherwise applies the user input rules", () => {
    expect(checkTypedTag("x/y")).toEqual({ reason: "InvalidChar", char: "/" });
    expect(checkTypedTag("x_y")).toEqual({ reason: "NoIssues" });
  });
});
