import { describe, expect, it } from "vitest";
import { mergeAccessDraft } from "../accessRows";
import type { ResourceAccessAssignment } from "../domain";

function assignment(id: number, role: string): ResourceAccessAssignment {
  return {
    grantee: {
      kind: "USER",
      id,
      key: `user:${id}`,
      name: `User ${id}`,
      detail: `user${id}`,
      available: true,
      effectiveRole: role,
      roleSources: [],
    },
    role,
  };
}

const roles = (draft: readonly ResourceAccessAssignment[]) => draft.map(({ grantee, role }) => [grantee.key, role]);

describe("mergeAccessDraft", () => {
  it("keeps independent local and latest changes", () => {
    const base = [assignment(1, "OWNER"), assignment(2, "VIEWER")];
    const local = [...base, assignment(3, "EDITOR")];
    const latest = [assignment(1, "OWNER"), assignment(2, "EDITOR")];

    const merged = mergeAccessDraft(base, local, latest);

    expect(roles(merged.draft)).toEqual([
      ["user:1", "OWNER"],
      ["user:2", "EDITOR"],
      ["user:3", "EDITOR"],
    ]);
    expect(merged.conflicts).toEqual([]);
  });

  it("merges the same change made on both sides without a conflict", () => {
    const base = [assignment(1, "OWNER"), assignment(2, "VIEWER")];
    const both = [assignment(1, "OWNER")];

    const merged = mergeAccessDraft(base, both, both);

    expect(roles(merged.draft)).toEqual([["user:1", "OWNER"]]);
    expect(merged.conflicts).toEqual([]);
  });

  it("reports a divergent change as a conflict and keeps the local choice in the draft", () => {
    const base = [assignment(1, "OWNER"), assignment(2, "VIEWER")];
    const local = [assignment(1, "OWNER"), assignment(2, "EDITOR")];
    const latest = [assignment(1, "OWNER")];

    const merged = mergeAccessDraft(base, local, latest);

    expect(roles(merged.draft)).toEqual([
      ["user:1", "OWNER"],
      ["user:2", "EDITOR"],
    ]);
    expect(merged.conflicts).toEqual([{ key: "user:2", local: local[1], latest: null }]);
  });
});
