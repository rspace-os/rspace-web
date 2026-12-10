import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { SaveIcon, TriangleAlertIcon } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { ResourceGranteeDirectoryEntry } from "@/modules/common/api/v2/generated/models/resourceGranteeDirectoryEntry";
import type { ResourceGranteeKind } from "@/modules/common/api/v2/generated/models/resourceGranteeKind";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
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
import { TooltipProvider } from "@/modules/common/ui/tooltip";
import { cn } from "@/modules/common/utils/cn";
import { GranteeIdentity, RoleMenu, RowActions } from "./AccessRowParts";
import {
  type AccessMergeConflict,
  type AccessRow,
  buildAccessRows,
  draftWithout,
  draftWithRestored,
  draftWithRole,
  mergeAccessDraft,
} from "./accessRows";
import type { AccessDocument, ResourceAccessAssignment } from "./domain";
import { accessDocument } from "./domain";
import { GranteePicker } from "./GranteePicker";
import type { AccessMutationFactories, AccessReplacementVariables, AccessResource } from "./resourceAccess";

/** The server's cap on user and group assignments per resource; the audience row does not count. */
const NAMED_ASSIGNMENT_LIMIT = 100;

export type ResourceAccessRole = {
  key: string;
  label: string;
  allowedGranteeKinds: readonly ResourceGranteeKind[];
};

export type ResourceAccessAdapter = {
  roles: readonly ResourceAccessRole[];
  ownerRole: string;
  defaultRole: string;
  allUsersRole: string;
  allUsersLabel: string;
  leaveLabel: string;
};

type Props = {
  resource: AccessResource;
  mutationOptions: AccessMutationFactories;
  resourceId: number;
  adapter: ResourceAccessAdapter;
  onLeave?: () => void;
  readOnly?: boolean;
  inheritedResource?: {
    href: string;
    label: string;
  };
};

/**
 * The draft and the saved document it started from, kept together so a dirty draft stays paired
 * with its version. `recovery` follows a stale save: fetching the latest document, that fetch
 * failing, then any conflicts waiting for a choice.
 */
type Editing = {
  base?: AccessDocument;
  draft: readonly ResourceAccessAssignment[];
  conflicts: readonly AccessMergeConflict[];
  recovery: "none" | "refreshing" | "failed" | "resolving";
};

const startedFrom = (document: AccessDocument): Editing => ({
  base: document,
  draft: document.assignments,
  conflicts: [],
  recovery: "none",
});

function isPinned({ base, draft, recovery }: Editing) {
  return base !== undefined && (recovery !== "none" || !sameDraft(draft, base.assignments));
}

function sameDraft(left: readonly ResourceAccessAssignment[], right: readonly ResourceAccessAssignment[]) {
  const rightByKey = new Map(right.map((assignment) => [assignment.grantee.key, assignment.role]));
  return (
    left.length === right.length &&
    left.every((assignment) => rightByKey.get(assignment.grantee.key) === assignment.role)
  );
}

export function ResourceAccessEditor(props: Props) {
  return <ResourceAccessEditorSession key={JSON.stringify([props.resource.name, props.resourceId])} {...props} />;
}

function ResourceAccessEditorSession({
  resource,
  mutationOptions,
  resourceId,
  adapter,
  onLeave,
  readOnly = false,
  inheritedResource,
}: Props) {
  const { t, i18n } = useTranslation("common");
  const queryClient = useQueryClient();
  const queryKey = resource.access.queryKey(resourceId);
  // Plain useQuery: the draft reconciles with refetches and keeps its denied state, which a boundary would discard.
  const access = useQuery({
    queryKey,
    queryFn: ({ signal }) => resource.access.request(resourceId, { signal }),
    select: accessDocument,
  });
  const accessDenied = access.error instanceof ApiV2ProblemError && [401, 403, 404].includes(access.error.status);
  const [accessWasDenied, setAccessWasDenied] = useState(false);
  const [editing, setEditing] = useState<Editing>({ draft: [], conflicts: [], recovery: "none" });
  // A dirty draft, or one in conflict recovery, stays pinned to the version it started from; a clean draft follows
  // the latest document, so refetches are adopted without copying them into state.
  const pinned = isPinned(editing);
  const { base, draft, conflicts, recovery } = pinned || !access.data ? editing : startedFrom(access.data);
  const [assignmentSearch, setAssignmentSearch] = useState("");
  const [announcement, setAnnouncement] = useState("");
  const [leaveOpen, setLeaveOpen] = useState(false);
  const statusRef = useRef<HTMLParagraphElement>(null);

  // Latches a denial: a later failed refetch replaces the 401/403/404 error, but the editor must stay closed until
  // a refetch succeeds.
  useEffect(() => {
    if (accessDenied) setAccessWasDenied(true);
    else if (access.isSuccess) setAccessWasDenied(false);
  }, [accessDenied, access.isSuccess]);

  const inherited = access.data?.inherited === true;
  const effectiveReadOnly = readOnly || inherited;
  const dirty = !effectiveReadOnly && base ? !sameDraft(draft, base.assignments) : false;
  const ownerCount = draft.filter(({ role }) => role === adapter.ownerRole).length;
  const roleLabel = (roleKey: string) =>
    adapter.roles.find(({ key }) => key === roleKey)?.label ?? t("resourceAccess.unknownRole");
  const ownerLabel = roleLabel(adapter.ownerRole);

  const refreshAfterConflict = async (original = base?.assignments ?? [], local = draft) => {
    setEditing((current) => ({ ...current, recovery: "refreshing" }));
    const latest = await access.refetch();
    if (latest.isSuccess && latest.data) {
      const merged = mergeAccessDraft(original, local, latest.data.assignments);
      setEditing({
        base: latest.data,
        draft: merged.draft,
        conflicts: merged.conflicts,
        recovery: merged.conflicts.length > 0 ? "resolving" : "none",
      });
      setAnnouncement(
        merged.conflicts.length > 0
          ? t("resourceAccess.conflictCount", { count: merged.conflicts.length })
          : t("resourceAccess.conflictMerged"),
      );
    } else {
      setEditing((current) => ({ ...current, recovery: "failed" }));
      setAnnouncement(t("resourceAccess.conflictRefreshError"));
    }
  };

  const saveOptions = mutationOptions.replaceAccess(queryClient, {
    mutation: {
      onSuccess: (document) => {
        queryClient.setQueryData(queryKey, document);
        setEditing(startedFrom(accessDocument(document)));
        setAnnouncement(t("resourceAccess.saved"));
        requestAnimationFrame(() => statusRef.current?.focus());
      },
      onError: async (error) => {
        if (error instanceof ApiV2ProblemError && error.status === 412) {
          await refreshAfterConflict();
        } else if (
          error instanceof ApiV2ProblemError &&
          error.problem?.code === "errors.api.v2.resourceAccess.assignmentLimit"
        ) {
          setAnnouncement(t("resourceAccess.assignmentLimitError", { limit: NAMED_ASSIGNMENT_LIMIT }));
        } else {
          setAnnouncement(t("resourceAccess.saveError"));
        }
      },
    },
  });
  const save = useMutation({
    ...saveOptions,
    mutationFn: ({ id, data, headers }: AccessReplacementVariables) =>
      resource.replaceAccess(id, data, headers).then(accessDocument),
  });
  // Recovery merges into the draft captured when it started, so the draft stays frozen until the merge lands.
  const busy = save.isPending || recovery === "refreshing";

  const leaveOptions = mutationOptions.leaveAccess(queryClient, {
    mutation: {
      onSuccess: () => {
        setLeaveOpen(false);
      },
      onError: () => setAnnouncement(t("resourceAccess.leaveError")),
    },
  });
  const leave = useMutation({ ...leaveOptions, mutationFn: ({ id }: { id: number }) => resource.leaveAccess(id) });

  const updateDraft = (
    change: (current: readonly ResourceAccessAssignment[]) => readonly ResourceAccessAssignment[],
  ) => {
    if (!base) return;
    const next = change(draft);
    setEditing({ base, draft: next, conflicts, recovery });
    if (save.isSuccess && !sameDraft(next, base.assignments)) {
      save.reset();
      setAnnouncement(t("resourceAccess.unsavedChanges"));
    }
  };

  const assignedKeys = new Set(draft.map(({ grantee }) => grantee.key));
  const namedAssignmentCount = draft.filter(({ grantee }) => grantee.kind !== "AUDIENCE").length;
  const canManage = !effectiveReadOnly && access.data?.caller.capabilities.canManageAssignments === true;

  const add = (grantee: ResourceGranteeDirectoryEntry, roleKey = adapter.defaultRole) => {
    if (grantee.kind !== "AUDIENCE" && namedAssignmentCount >= NAMED_ASSIGNMENT_LIMIT) {
      setAnnouncement(t("resourceAccess.assignmentLimitError", { limit: NAMED_ASSIGNMENT_LIMIT }));
      return;
    }
    const role = adapter.roles.find(
      ({ key, allowedGranteeKinds }) => key === roleKey && allowedGranteeKinds.includes(grantee.kind),
    );
    if (!role) return;
    updateDraft((current) => [
      ...current,
      { grantee: { ...grantee, available: true, effectiveRole: null, roleSources: [] }, role: role.key },
    ]);
    setAnnouncement(t("resourceAccess.stagedAdd", { name: grantee.name }));
  };

  if (access.isPending)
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
  if (accessDenied || accessWasDenied || !access.data) return <p role="alert">{t("resourceAccess.loadError")}</p>;

  const saved = { ...access.data, assignments: base?.assignments ?? access.data.assignments };
  const rows = buildAccessRows(saved.assignments, draft, saved.caller.granteeKey, i18n.resolvedLanguage);
  const normalizedSearch = assignmentSearch.trim().toLocaleLowerCase(i18n.resolvedLanguage);
  const visibleRows = normalizedSearch
    ? rows.filter(({ assignment }) =>
        [assignment.grantee.name, assignment.grantee.detail, assignment.grantee.key].some((value) =>
          value?.toLocaleLowerCase(i18n.resolvedLanguage).includes(normalizedSearch),
        ),
      )
    : rows;
  const invariantBroken = !inherited && ownerCount === 0;

  const stagedLabelFor = (row: AccessRow): string | null => {
    if (row.status === "added") return t("resourceAccess.staged.added", { role: roleLabel(row.assignment.role) });
    if (row.status === "changed")
      return t("resourceAccess.staged.changed", {
        from: roleLabel(row.fromRole ?? row.assignment.role),
        to: roleLabel(row.assignment.role),
      });
    if (row.status === "removed") return t("resourceAccess.staged.removed");
    return null;
  };

  /** Why this row's role cannot be changed, or null when it can. */
  const manageBlockedReason = (row: AccessRow): string | null => {
    if (!canManage) return t("resourceAccess.viewOnly");
    if (row.assignment.role === adapter.ownerRole) {
      if (!saved.caller.capabilities.canManageOwners) return t("resourceAccess.ownerOnly", { role: ownerLabel });
      if (ownerCount === 1 && row.status !== "removed") return t("resourceAccess.lastOwner", { role: ownerLabel });
    }
    return null;
  };

  /**
   * Why this row's action is blocked. Leaving is its own server-computed capability: a caller may
   * leave a resource they cannot otherwise administer, and the server already accounts for the
   * scheme's required roles, so it is not gated on managing assignments.
   */
  const actionBlockedReason = (row: AccessRow): string | null => {
    if (row.isSelf) {
      return saved.caller.capabilities.canLeave ? null : t("resourceAccess.lastOwner", { role: ownerLabel });
    }
    return manageBlockedReason(row);
  };

  const rolesFor = (row: AccessRow) =>
    adapter.roles.filter(
      ({ key, allowedGranteeKinds }) =>
        allowedGranteeKinds.includes(row.assignment.grantee.kind) &&
        (key !== adapter.ownerRole || saved.caller.capabilities.canManageOwners),
    );

  const resolveConflict = (item: AccessMergeConflict, choice: "local" | "latest") => {
    const assignment = choice === "local" ? item.local : item.latest;
    setEditing((current) => {
      const without = current.draft.filter(({ grantee }) => grantee.key !== item.key);
      const remaining = current.conflicts.filter(({ key }) => key !== item.key);
      return {
        ...current,
        draft: assignment ? [...without, assignment] : without,
        conflicts: remaining,
        // Resolving the last conflict ends recovery, so later refetches are adopted again.
        recovery: remaining.length > 0 ? "resolving" : "none",
      };
    });
  };

  const roleMenuFor = (row: AccessRow) => {
    if (effectiveReadOnly) {
      return <span>{roleLabel(row.assignment.role)}</span>;
    }
    return (
      <RoleMenu
        row={row}
        label={roleLabel(row.assignment.role)}
        roles={rolesFor(row)}
        // A row staged for removal keeps its role visible but frozen until it is restored.
        disabled={row.status === "removed" || !row.assignment.grantee.available}
        lockReason={manageBlockedReason(row)}
        onChange={(role) => updateDraft((current) => draftWithRole(current, row.key, role))}
      />
    );
  };

  const actionsFor = (row: AccessRow) =>
    effectiveReadOnly ? null : (
      <RowActions
        row={row}
        leaveLabel={adapter.leaveLabel}
        blockedReason={actionBlockedReason(row)}
        onRemove={() => updateDraft((current) => draftWithout(current, row.key))}
        onRestore={() => updateDraft((current) => draftWithRestored(saved.assignments, current, row.assignment))}
        onLeave={() => setLeaveOpen(true)}
      />
    );

  return (
    <TooltipProvider>
      <fieldset disabled={busy} className="min-w-0 space-y-4 overflow-x-clip">
        <DirtyNavigationGuard dirty={dirty} />
        {inherited ? (
          <Alert>
            <AlertTitle>{t("resourceAccess.inherited")}</AlertTitle>
            {inheritedResource ? (
              <AlertDescription>
                <a href={inheritedResource.href} className="underline underline-offset-2">
                  {inheritedResource.label}
                </a>
              </AlertDescription>
            ) : null}
          </Alert>
        ) : null}
        {canManage ? (
          <div className="flex flex-wrap items-end gap-2">
            <div className="min-w-56 flex-1">
              <GranteePicker
                resource={resource}
                resourceId={resourceId}
                assignedKeys={assignedKeys}
                disabled={namedAssignmentCount >= NAMED_ASSIGNMENT_LIMIT}
                onPick={(grantee) => add(grantee)}
              />
            </div>
            <p className="text-sm text-muted-foreground">
              {t("resourceAccess.assignmentCount", { count: namedAssignmentCount, limit: NAMED_ASSIGNMENT_LIMIT })}
            </p>
          </div>
        ) : null}

        {!inherited || saved.assignments.length > 0 ? (
          <>
            <label className="block max-w-sm space-y-1 text-sm">
              <span>{t("resourceAccess.searchAssigned")}</span>
              <input
                type="search"
                className="h-9 w-full rounded-sm border bg-background px-3"
                value={assignmentSearch}
                onChange={(event) => setAssignmentSearch(event.currentTarget.value)}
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
                  {visibleRows.map((row) => (
                    <TableRow key={row.key} className={cn(row.status === "removed" && "opacity-60")}>
                      <TableCell className="align-middle">
                        <GranteeIdentity row={row} stagedLabel={stagedLabelFor(row)} />
                      </TableCell>
                      <TableCell className="align-middle">{roleMenuFor(row)}</TableCell>
                      <TableCell className="align-middle text-right">{actionsFor(row)}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>

            {/* Narrow screens: the same rows as cards, identity then controls, no horizontal scrolling. */}
            <ul aria-label={t("resourceAccess.assignments")} className="space-y-2 sm:hidden">
              {visibleRows.map((row) => (
                <li key={row.key} className={cn("rounded-sm border p-3", row.status === "removed" && "opacity-60")}>
                  <GranteeIdentity row={row} stagedLabel={stagedLabelFor(row)} />
                  <div className="mt-2 flex flex-wrap items-center gap-2">
                    {roleMenuFor(row)}
                    {actionsFor(row)}
                  </div>
                </li>
              ))}
            </ul>
          </>
        ) : null}

        {invariantBroken ? (
          <Alert variant="destructive" className="rounded-sm">
            <TriangleAlertIcon aria-hidden="true" />
            <AlertTitle>{t("resourceAccess.ownerInvariant", { role: ownerLabel })}</AlertTitle>
          </Alert>
        ) : null}

        {recovery !== "none" ? (
          <Alert variant="destructive" className="rounded-sm">
            <AlertTitle>{t("resourceAccess.conflictTitle")}</AlertTitle>
            <AlertDescription className="space-y-2">
              {recovery === "refreshing" ? <p role="status">{t("resourceAccess.refreshingLatest")}</p> : null}
              {recovery === "failed" ? (
                <Button type="button" variant="outline" onClick={() => void refreshAfterConflict()}>
                  {t("resourceAccess.retryLatest")}
                </Button>
              ) : null}
              {conflicts.map((item) => (
                <div key={item.key} className="rounded-sm border p-3">
                  <p className="font-medium">{item.local?.grantee.name ?? item.latest?.grantee.name ?? item.key}</p>
                  <div className="mt-2 flex flex-wrap gap-2">
                    <Button type="button" variant="outline" onClick={() => resolveConflict(item, "local")}>
                      {t("resourceAccess.keepMine")}
                    </Button>
                    <Button type="button" variant="outline" onClick={() => resolveConflict(item, "latest")}>
                      {t("resourceAccess.useLatest")}
                    </Button>
                  </div>
                </div>
              ))}
            </AlertDescription>
          </Alert>
        ) : null}

        {canManage ? (
          <div className="flex flex-wrap items-center justify-end gap-2">
            {/* Not a live region: the user just made the change, and the row dots already mark it. */}
            {dirty ? (
              <p className="mr-auto flex items-center gap-1.5 text-xs text-amber-700 dark:text-amber-400">
                <TriangleAlertIcon className="size-3.5 shrink-0" aria-hidden="true" />
                {t("resourceAccess.unsavedChanges")}
              </p>
            ) : null}
            <Button
              type="button"
              variant="outline"
              className="rounded-sm"
              disabled={!dirty || busy}
              onClick={() => {
                setEditing(startedFrom(access.data));
                setAnnouncement(t("resourceAccess.cancelled"));
              }}
            >
              {t("actions.cancel")}
            </Button>
            <Button
              type="button"
              className="rounded-sm"
              aria-busy={save.isPending}
              disabled={!dirty || save.isPending || invariantBroken || recovery !== "none"}
              onClick={() =>
                save.mutate({
                  id: resourceId,
                  data: { assignments: draft.map(({ grantee, role }) => ({ granteeKey: grantee.key, role })) },
                  headers: { "If-Match": `"${base?.version ?? -1}"` },
                })
              }
            >
              <SaveIcon aria-hidden="true" />
              {t("resourceAccess.saveChanges")}
            </Button>
          </div>
        ) : null}

        <p
          ref={statusRef}
          role="status"
          aria-live="polite"
          tabIndex={-1}
          className="text-sm text-muted-foreground outline-none"
        >
          {save.isPending ? t("resourceAccess.saving") : announcement}
        </p>

        <AlertDialog open={leaveOpen} onOpenChange={(open) => !leave.isPending && setLeaveOpen(open)}>
          <AlertDialogContent>
            <AlertDialogHeader>
              <AlertDialogTitle>{adapter.leaveLabel}</AlertDialogTitle>
              <AlertDialogDescription>{t("resourceAccess.leaveConfirm")}</AlertDialogDescription>
            </AlertDialogHeader>
            <AlertDialogFooter>
              <AlertDialogCancel disabled={leave.isPending}>{t("actions.cancel")}</AlertDialogCancel>
              <AlertDialogAction
                variant="destructive"
                disabled={leave.isPending}
                // Per-call callbacks stop when this resource session unmounts.
                onClick={() => leave.mutate({ id: resourceId }, { onSuccess: () => onLeave?.() })}
              >
                {adapter.leaveLabel}
              </AlertDialogAction>
            </AlertDialogFooter>
          </AlertDialogContent>
        </AlertDialog>
      </fieldset>
    </TooltipProvider>
  );
}
