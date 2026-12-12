import { compact, differenceBy, keyBy, uniq } from "es-toolkit";
import type { ResourceAccessAssignment } from "./domain";

/** How a row differs from the saved access document. */
export type AccessRowStatus = "unchanged" | "added" | "changed" | "removed";

export type AccessRow = {
  key: string;
  assignment: ResourceAccessAssignment;
  status: AccessRowStatus;
  /** The saved role, when the draft changed or dropped it. */
  fromRole: string | null;
  /** This row is the caller's own direct assignment. */
  isSelf: boolean;
};

export type AccessMergeConflict = {
  key: string;
  local: ResourceAccessAssignment | null;
  latest: ResourceAccessAssignment | null;
};

/**
 * Grantee keys are kind-prefixed ("user:11", "group:41"), so they never collide with prototype names when used
 * as plain-object keys by `keyBy`.
 */
const granteeKey = (assignment: ResourceAccessAssignment) => assignment.grantee.key;

function sameAssignment(
  left: ResourceAccessAssignment | null | undefined,
  right: ResourceAccessAssignment | null | undefined,
): boolean {
  return (left?.role ?? null) === (right?.role ?? null) && Boolean(left) === Boolean(right);
}

/** Pure, key-based three-way merge. Only independent or identical changes merge automatically. */
export function mergeAccessDraft(
  base: readonly ResourceAccessAssignment[],
  local: readonly ResourceAccessAssignment[],
  latest: readonly ResourceAccessAssignment[],
): { draft: ResourceAccessAssignment[]; conflicts: AccessMergeConflict[] } {
  const baseByKey = keyBy(base, granteeKey);
  const localByKey = keyBy(local, granteeKey);
  const latestByKey = keyBy(latest, granteeKey);
  const draft: ResourceAccessAssignment[] = [];
  const conflicts: AccessMergeConflict[] = [];
  for (const key of uniq([...base, ...local, ...latest].map(granteeKey))) {
    const before = baseByKey[key] ?? null;
    const mine = localByKey[key] ?? null;
    const theirs = latestByKey[key] ?? null;
    let chosen: ResourceAccessAssignment | null;
    if (sameAssignment(mine, before)) chosen = theirs;
    else if (sameAssignment(theirs, before) || sameAssignment(mine, theirs)) chosen = mine;
    else {
      conflicts.push({ key, local: mine, latest: theirs });
      chosen = mine;
    }
    if (chosen) draft.push(chosen);
  }
  return { draft, conflicts };
}

/**
 * The rows to display, which is not the same as the draft: an assignment staged for removal stays
 * visible so it can be reviewed and restored before saving. The save payload is still the draft.
 */
export function buildAccessRows(
  saved: readonly ResourceAccessAssignment[],
  draft: readonly ResourceAccessAssignment[],
  callerKey: string | null | undefined,
  locale?: string,
): AccessRow[] {
  const draftByKey = keyBy(draft, granteeKey);
  const row = (assignment: ResourceAccessAssignment, status: AccessRowStatus, fromRole: string | null): AccessRow => ({
    key: assignment.grantee.key,
    assignment,
    status,
    fromRole,
    isSelf: callerKey != null && assignment.grantee.key === callerKey,
  });

  const rows = [
    ...saved.map((savedAssignment) => {
      const drafted = draftByKey[granteeKey(savedAssignment)] ?? null;
      if (!drafted) return row(savedAssignment, "removed", savedAssignment.role);
      return drafted.role === savedAssignment.role
        ? row(drafted, "unchanged", null)
        : row(drafted, "changed", savedAssignment.role);
    }),
    ...differenceBy(draft, saved, granteeKey).map((assignment) => row(assignment, "added", null)),
  ];
  const collator = new Intl.Collator(locale, { sensitivity: "base", numeric: true });
  return rows.toSorted(
    (left, right) =>
      collator.compare(left.assignment.grantee.name, right.assignment.grantee.name) ||
      left.assignment.grantee.kind.localeCompare(right.assignment.grantee.kind) ||
      left.key.localeCompare(right.key),
  );
}

/**
 * Puts a restored assignment back where it was saved, so restoring does not shuffle the list.
 * Additions keep their append order after the saved rows.
 */
export function draftWithRestored(
  saved: readonly ResourceAccessAssignment[],
  draft: readonly ResourceAccessAssignment[],
  restored: ResourceAccessAssignment,
): ResourceAccessAssignment[] {
  // Later entries win, so the restored assignment replaces any drafted one with the same key.
  const byKey = keyBy([...draft, restored], granteeKey);
  return [
    ...compact(saved.map((savedAssignment) => byKey[granteeKey(savedAssignment)])),
    ...differenceBy(draft, saved, granteeKey),
  ];
}
