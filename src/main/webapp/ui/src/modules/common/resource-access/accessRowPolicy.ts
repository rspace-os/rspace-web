import type { AccessRow } from "./accessRows";
import type { ResourceAccessRole } from "./domain";

/** Why a row is locked; the view turns the code into a translated message. */
export type AccessBlockedReason = "viewOnly" | "ownerOnly" | "lastOwner";

export type AccessRowPolicy = {
  canManage: boolean;
  canManageOwners: boolean;
  canLeave: boolean;
  ownerRole: string;
  ownerCount: number;
};

/** Why this row's role cannot be changed, or null when it can. */
export function manageBlockedReason(row: AccessRow, policy: AccessRowPolicy): AccessBlockedReason | null {
  if (!policy.canManage) return "viewOnly";
  if (row.assignment.role === policy.ownerRole) {
    if (!policy.canManageOwners) return "ownerOnly";
    if (policy.ownerCount === 1 && row.status !== "removed") return "lastOwner";
  }
  return null;
}

/**
 * Why this row's action is blocked. Leaving is its own server-computed capability: a caller may
 * leave a resource they cannot otherwise administer, and the server already accounts for the
 * scheme's required roles, so it is not gated on managing assignments.
 */
export function actionBlockedReason(row: AccessRow, policy: AccessRowPolicy): AccessBlockedReason | null {
  if (row.isSelf) return policy.canLeave ? null : "lastOwner";
  return manageBlockedReason(row, policy);
}

/** The roles this row may be given: those allowed for its grantee kind, and the owner role only for owner managers. */
export function rolesFor(
  row: AccessRow,
  roles: readonly ResourceAccessRole[],
  policy: AccessRowPolicy,
): ResourceAccessRole[] {
  return roles.filter(
    ({ key, allowedGranteeKinds }) =>
      allowedGranteeKinds.includes(row.assignment.grantee.kind) && (key !== policy.ownerRole || policy.canManageOwners),
  );
}

/** Rows whose grantee name, detail or key contains the search text, ignoring case. */
export function filterAccessRows(rows: readonly AccessRow[], search: string, locale?: string): readonly AccessRow[] {
  const normalized = search.trim().toLocaleLowerCase(locale);
  if (!normalized) return rows;
  return rows.filter(({ assignment }) =>
    [assignment.grantee.name, assignment.grantee.detail, assignment.grantee.key].some((value) =>
      value?.toLocaleLowerCase(locale).includes(normalized),
    ),
  );
}
