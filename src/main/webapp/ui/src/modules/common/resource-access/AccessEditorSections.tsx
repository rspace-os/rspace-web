import { SaveIcon, TriangleAlertIcon } from "lucide-react";
import type { RefObject } from "react";
import { useTranslation } from "react-i18next";
import type { ResourceGranteeDirectoryEntry } from "@/modules/common/api/v2/generated/models/resourceGranteeDirectoryEntry";
import { Alert, AlertDescription, AlertTitle } from "@/modules/common/ui/alert";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/modules/common/ui/alert-dialog";
import { Button } from "@/modules/common/ui/button";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/modules/common/ui/table";
import { cn } from "@/modules/common/utils/cn";
import { GranteeIdentity, RoleMenu, RowActions } from "./AccessRowParts";
import type { AccessBlockedReason } from "./accessRowPolicy";
import type { AccessMergeConflict, AccessRow } from "./accessRows";
import type { ResourceAccessRole } from "./domain";
import { GranteePicker } from "./GranteePicker";
import type { AccessResource } from "./resourceAccess";

export function AccessEditorSkeleton() {
  const { t } = useTranslation("common");
  return (
    <div aria-busy="true" className="min-w-0 space-y-4 overflow-x-clip">
      <p role="status" className="sr-only">
        {t("resourceAccess.loading")}
      </p>
      <div aria-hidden="true" className="space-y-4">
        <Skeleton className="h-14 w-full max-w-sm" />
        <Skeleton className="h-9 w-full" />
        {[0, 1, 2, 3].map((row) => (
          <Skeleton key={row} className="h-24 w-full sm:h-14" />
        ))}
      </div>
    </div>
  );
}

export function InheritedAccessNotice({ source }: { source?: { href: string; label: string } }) {
  const { t } = useTranslation("common");
  return (
    <Alert>
      <AlertTitle>{t("resourceAccess.inherited")}</AlertTitle>
      {source ? (
        <AlertDescription>
          <a href={source.href} className="underline underline-offset-2">
            {source.label}
          </a>
        </AlertDescription>
      ) : null}
    </Alert>
  );
}

export function AddGranteeBar({
  resource,
  resourceId,
  assignedKeys,
  count,
  limit,
  onPick,
}: {
  resource: AccessResource;
  resourceId: number;
  assignedKeys: ReadonlySet<string>;
  count: number;
  limit: number;
  onPick: (grantee: ResourceGranteeDirectoryEntry) => void;
}) {
  const { t } = useTranslation("common");
  return (
    <div className="flex flex-wrap items-end gap-2">
      <div className="min-w-56 flex-1">
        <GranteePicker
          resource={resource}
          resourceId={resourceId}
          assignedKeys={assignedKeys}
          disabled={count >= limit}
          onPick={onPick}
        />
      </div>
      <p className="text-sm text-muted-foreground">{t("resourceAccess.assignmentCount", { count, limit })}</p>
    </div>
  );
}

/** What each row's role and action controls need; the table and the card list render them the same way. */
export type AccessRowControls = {
  readOnly: boolean;
  leaveLabel: string;
  ownerLabel: string;
  roleLabel: (roleKey: string) => string;
  rolesFor: (row: AccessRow) => readonly ResourceAccessRole[];
  manageBlockedReason: (row: AccessRow) => AccessBlockedReason | null;
  actionBlockedReason: (row: AccessRow) => AccessBlockedReason | null;
  onRoleChange: (row: AccessRow, role: string) => void;
  onRemove: (row: AccessRow) => void;
  onRestore: (row: AccessRow) => void;
  onLeave: () => void;
};

function useRowText(controls: AccessRowControls) {
  const { t } = useTranslation("common");
  const { roleLabel, ownerLabel } = controls;
  const blockedText = (reason: AccessBlockedReason | null): string | null => {
    switch (reason) {
      case null:
        return null;
      case "viewOnly":
        return t("resourceAccess.viewOnly");
      case "ownerOnly":
        return t("resourceAccess.ownerOnly", { role: ownerLabel });
      case "lastOwner":
        return t("resourceAccess.lastOwner", { role: ownerLabel });
    }
  };
  const stagedLabel = (row: AccessRow): string | null => {
    if (row.status === "added") return t("resourceAccess.staged.added", { role: roleLabel(row.assignment.role) });
    if (row.status === "changed")
      return t("resourceAccess.staged.changed", {
        from: roleLabel(row.fromRole ?? row.assignment.role),
        to: roleLabel(row.assignment.role),
      });
    if (row.status === "removed") return t("resourceAccess.staged.removed");
    return null;
  };
  return { blockedText, stagedLabel };
}

function RoleControl({ row, controls }: { row: AccessRow; controls: AccessRowControls }) {
  const { blockedText } = useRowText(controls);
  const label = controls.roleLabel(row.assignment.role);
  if (controls.readOnly) return <span>{label}</span>;
  return (
    <RoleMenu
      row={row}
      label={label}
      roles={controls.rolesFor(row)}
      // A row staged for removal keeps its role visible but frozen until it is restored.
      disabled={row.status === "removed" || !row.assignment.grantee.available}
      lockReason={blockedText(controls.manageBlockedReason(row))}
      onChange={(role) => controls.onRoleChange(row, role)}
    />
  );
}

function ActionControl({ row, controls }: { row: AccessRow; controls: AccessRowControls }) {
  const { blockedText } = useRowText(controls);
  if (controls.readOnly) return null;
  return (
    <RowActions
      row={row}
      leaveLabel={controls.leaveLabel}
      blockedReason={blockedText(controls.actionBlockedReason(row))}
      onRemove={() => controls.onRemove(row)}
      onRestore={() => controls.onRestore(row)}
      onLeave={controls.onLeave}
    />
  );
}

function RowIdentity({ row, controls }: { row: AccessRow; controls: AccessRowControls }) {
  const { stagedLabel } = useRowText(controls);
  return <GranteeIdentity row={row} stagedLabel={stagedLabel(row)} />;
}

export function AccessAssignmentList({
  rows,
  search,
  onSearchChange,
  controls,
}: {
  rows: readonly AccessRow[];
  search: string;
  onSearchChange: (search: string) => void;
  controls: AccessRowControls;
}) {
  const { t } = useTranslation("common");
  return (
    <>
      <label className="block max-w-sm space-y-1 text-sm">
        <span>{t("resourceAccess.searchAssigned")}</span>
        <input
          type="search"
          className="h-9 w-full rounded-sm border bg-background px-3"
          value={search}
          onChange={(event) => onSearchChange(event.currentTarget.value)}
        />
      </label>

      {/* Wide screens: one table ordered by grantee. */}
      <div className="max-sm:hidden">
        <Table aria-label={t("resourceAccess.assignments")}>
          <TableHeader>
            <TableRow>
              <TableHead>{t("resourceAccess.userOrGroup")}</TableHead>
              <TableHead>{t("resourceAccess.directRole")}</TableHead>
              <TableHead>
                <span className="sr-only">{t("resourceAccess.actions")}</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((row) => (
              <TableRow key={row.key} className={cn(row.status === "removed" && "opacity-60")}>
                <TableCell className="align-middle">
                  <RowIdentity row={row} controls={controls} />
                </TableCell>
                <TableCell className="align-middle">
                  <RoleControl row={row} controls={controls} />
                </TableCell>
                <TableCell className="align-middle text-right">
                  <ActionControl row={row} controls={controls} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>

      {/* Narrow screens: the same rows as cards, identity then controls, no horizontal scrolling. */}
      <ul aria-label={t("resourceAccess.assignments")} className="space-y-2 sm:hidden">
        {rows.map((row) => (
          <li key={row.key} className={cn("rounded-sm border p-3", row.status === "removed" && "opacity-60")}>
            <RowIdentity row={row} controls={controls} />
            <div className="mt-2 flex flex-wrap items-center gap-2">
              <RoleControl row={row} controls={controls} />
              <ActionControl row={row} controls={controls} />
            </div>
          </li>
        ))}
      </ul>
    </>
  );
}

export function OwnerInvariantAlert({ ownerLabel }: { ownerLabel: string }) {
  const { t } = useTranslation("common");
  return (
    <Alert variant="destructive" className="rounded-sm">
      <TriangleAlertIcon aria-hidden="true" />
      <AlertTitle>{t("resourceAccess.ownerInvariant", { role: ownerLabel })}</AlertTitle>
    </Alert>
  );
}

export function ConflictRecoveryAlert({
  recovery,
  conflicts,
  onRetry,
  onResolve,
}: {
  recovery: "refreshing" | "failed" | "resolving";
  conflicts: readonly AccessMergeConflict[];
  onRetry: () => void;
  onResolve: (item: AccessMergeConflict, choice: "local" | "latest") => void;
}) {
  const { t } = useTranslation("common");
  return (
    <Alert variant="destructive" className="rounded-sm">
      <AlertTitle>{t("resourceAccess.conflictTitle")}</AlertTitle>
      <AlertDescription className="space-y-2">
        {recovery === "refreshing" ? <p role="status">{t("resourceAccess.refreshingLatest")}</p> : null}
        {recovery === "failed" ? (
          <Button type="button" variant="outline" onClick={onRetry}>
            {t("resourceAccess.retryLatest")}
          </Button>
        ) : null}
        {conflicts.map((item) => (
          <div key={item.key} className="rounded-sm border p-3">
            <p className="font-medium">{item.local?.grantee.name ?? item.latest?.grantee.name ?? item.key}</p>
            <div className="mt-2 flex flex-wrap gap-2">
              <Button type="button" variant="outline" onClick={() => onResolve(item, "local")}>
                {t("resourceAccess.keepMine")}
              </Button>
              <Button type="button" variant="outline" onClick={() => onResolve(item, "latest")}>
                {t("resourceAccess.useLatest")}
              </Button>
            </div>
          </div>
        ))}
      </AlertDescription>
    </Alert>
  );
}

export function AccessSaveBar({
  dirty,
  busy,
  saving,
  saveBlocked,
  onCancel,
  onSave,
}: {
  dirty: boolean;
  busy: boolean;
  saving: boolean;
  saveBlocked: boolean;
  onCancel: () => void;
  onSave: () => void;
}) {
  const { t } = useTranslation("common");
  return (
    <div className="flex flex-wrap items-center justify-end gap-2">
      {/* Not a live region: the user just made the change, and the row dots already mark it. */}
      {dirty ? (
        <p className="mr-auto flex items-center gap-1.5 text-xs text-amber-700 dark:text-amber-400">
          <TriangleAlertIcon className="size-3.5 shrink-0" aria-hidden="true" />
          {t("resourceAccess.unsavedChanges")}
        </p>
      ) : null}
      <Button type="button" variant="outline" className="rounded-sm" disabled={!dirty || busy} onClick={onCancel}>
        {t("actions.cancel")}
      </Button>
      <Button
        type="button"
        className="rounded-sm"
        aria-busy={saving}
        disabled={!dirty || saving || saveBlocked}
        onClick={onSave}
      >
        <SaveIcon aria-hidden="true" />
        {t("resourceAccess.saveChanges")}
      </Button>
    </div>
  );
}

export function AccessStatus({
  statusRef,
  saving,
  announcement,
}: {
  statusRef: RefObject<HTMLParagraphElement | null>;
  saving: boolean;
  announcement: string;
}) {
  const { t } = useTranslation("common");
  return (
    <p
      ref={statusRef}
      role="status"
      aria-live="polite"
      tabIndex={-1}
      className="text-sm text-muted-foreground outline-none"
    >
      {saving ? t("resourceAccess.saving") : announcement}
    </p>
  );
}

export function LeaveAccessDialog({
  open,
  onOpenChange,
  leaving,
  leaveLabel,
  onConfirm,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  leaving: boolean;
  leaveLabel: string;
  onConfirm: () => void;
}) {
  const { t } = useTranslation("common");
  return (
    <AlertDialog open={open} onOpenChange={(next) => !leaving && onOpenChange(next)}>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>{leaveLabel}</AlertDialogTitle>
          <AlertDialogDescription>{t("resourceAccess.leaveConfirm")}</AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel disabled={leaving}>{t("actions.cancel")}</AlertDialogCancel>
          <AlertDialogAction variant="destructive" disabled={leaving} onClick={onConfirm}>
            {leaveLabel}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
