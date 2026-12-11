import { describe, expect, it } from "vitest";
import { type AccessRowPolicy, actionBlockedReason, manageBlockedReason, rolesFor } from "../accessRowPolicy";
import type { AccessRow } from "../accessRows";
import type { ResourceAccessRole } from "../domain";

function row(role: string, overrides: Partial<AccessRow> = {}): AccessRow {
  return {
    key: "user:1",
    assignment: {
      grantee: {
        kind: "USER",
        id: 1,
        key: "user:1",
        name: "User 1",
        detail: "user1",
        available: true,
        effectiveRole: role,
        roleSources: [],
      },
      role,
    },
    status: "unchanged",
    fromRole: null,
    isSelf: false,
    ...overrides,
  };
}

const policy: AccessRowPolicy = {
  canManage: true,
  canManageOwners: true,
  canLeave: true,
  ownerRole: "OWNER",
  ownerCount: 2,
};

describe("access row policy", () => {
  it("locks an owner row for a caller who cannot manage owners", () => {
    expect(manageBlockedReason(row("OWNER"), { ...policy, canManageOwners: false })).toBe("ownerOnly");
  });

  it("locks the last owner until it is staged for removal", () => {
    const lastOwner = { ...policy, ownerCount: 1 };
    expect(manageBlockedReason(row("OWNER"), lastOwner)).toBe("lastOwner");
    expect(manageBlockedReason(row("OWNER", { status: "removed" }), lastOwner)).toBeNull();
  });

  it("lets the caller leave only when the server allows it, even without managing assignments", () => {
    const self = row("EDITOR", { isSelf: true });
    expect(actionBlockedReason(self, { ...policy, canManage: false })).toBeNull();
    expect(actionBlockedReason(self, { ...policy, canLeave: false })).toBe("lastOwner");
  });

  it("offers the owner role only to owner managers", () => {
    const roles: ResourceAccessRole[] = [
      { key: "OWNER", label: "Owner", allowedGranteeKinds: ["USER"] },
      { key: "EDITOR", label: "Editor", allowedGranteeKinds: ["USER"] },
    ];
    expect(rolesFor(row("EDITOR"), roles, { ...policy, canManageOwners: false }).map(({ key }) => key)).toEqual([
      "EDITOR",
    ]);
  });
});
