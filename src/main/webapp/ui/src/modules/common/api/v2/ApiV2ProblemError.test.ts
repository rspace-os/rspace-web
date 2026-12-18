import { describe, expect, it } from "vitest";
import { ApiV2Error, ApiV2ProblemError, isApiV2Problem } from "./ApiV2ProblemError";

describe("isApiV2Problem", () => {
  const conflict = new ApiV2ProblemError(409, "errors.api.v2.conflict", "Conflict");
  const bare = new ApiV2ProblemError(412, undefined, "Precondition failed");

  it.each([
    ["any problem without criteria", conflict, {}, true],
    ["another error class", new ApiV2Error("x", { status: 409 }), {}, false],
    ["a non-error", { status: 409 }, {}, false],
    ["a matching status", conflict, { status: 409 }, true],
    ["a different status", conflict, { status: 412 }, false],
    ["a status list containing it", conflict, { status: [409, 412] }, true],
    ["a matching code", conflict, { code: "errors.api.v2.conflict" }, true],
    ["a code list containing it", conflict, { code: ["a", "errors.api.v2.conflict"] }, true],
    ["a different code", conflict, { code: "errors.api.v2.forbidden" }, false],
    ["a code on a problem without one", bare, { code: "errors.api.v2.conflict" }, false],
    ["both criteria matching", conflict, { status: 409, code: "errors.api.v2.conflict" }, true],
    ["status matching but code not", conflict, { status: 409, code: "other" }, false],
  ] as const)("%s", (_name, error, criteria, expected) => {
    expect(isApiV2Problem(error, criteria)).toBe(expected);
  });
});
