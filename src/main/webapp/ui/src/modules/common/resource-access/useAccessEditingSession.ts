import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { ResourceGranteeDirectoryEntry } from "@/modules/common/api/v2/generated/models/resourceGranteeDirectoryEntry";
import {
  type AccessMergeConflict,
  type AccessRow,
  draftWithout,
  draftWithRestored,
  draftWithRole,
  mergeAccessDraft,
} from "./accessRows";
import type { AccessDocument, ResourceAccessAdapter, ResourceAccessAssignment } from "./domain";
import { accessDocument } from "./domain";
import type { AccessMutationFactories, AccessReplacementVariables, AccessResource } from "./resourceAccess";

/** The server's cap on user and group assignments per resource; the audience row does not count. */
export const NAMED_ASSIGNMENT_LIMIT = 100;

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

type SessionOptions = {
  resource: AccessResource;
  mutationOptions: AccessMutationFactories;
  resourceId: number;
  adapter: ResourceAccessAdapter;
  readOnly: boolean;
  onLeave?: () => void;
};

/** One resource's access editing session: the saved document, the draft, conflict recovery, save and leave. */
export function useAccessEditingSession({
  resource,
  mutationOptions,
  resourceId,
  adapter,
  readOnly,
  onLeave,
}: SessionOptions) {
  const { t } = useTranslation("common");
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
  const savedAssignments = base?.assignments ?? access.data?.assignments ?? [];
  const caller = access.data?.caller;
  const canManage = !effectiveReadOnly && caller?.capabilities.canManageAssignments === true;
  const ownerCount = draft.filter(({ role }) => role === adapter.ownerRole).length;
  const namedAssignmentCount = draft.filter(({ grantee }) => grantee.kind !== "AUDIENCE").length;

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

  const add = (grantee: ResourceGranteeDirectoryEntry) => {
    if (grantee.kind !== "AUDIENCE" && namedAssignmentCount >= NAMED_ASSIGNMENT_LIMIT) {
      setAnnouncement(t("resourceAccess.assignmentLimitError", { limit: NAMED_ASSIGNMENT_LIMIT }));
      return;
    }
    const role = adapter.roles.find(
      ({ key, allowedGranteeKinds }) => key === adapter.defaultRole && allowedGranteeKinds.includes(grantee.kind),
    );
    if (!role) return;
    updateDraft((current) => [
      ...current,
      { grantee: { ...grantee, available: true, effectiveRole: null, roleSources: [] }, role: role.key },
    ]);
    setAnnouncement(t("resourceAccess.stagedAdd", { name: grantee.name }));
  };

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

  return {
    access,
    denied: accessDenied || accessWasDenied,
    inherited,
    effectiveReadOnly,
    savedAssignments,
    caller,
    draft,
    dirty,
    busy,
    canManage,
    ownerCount,
    namedAssignmentCount,
    recovery,
    conflicts,
    announcement,
    statusRef,
    saving: save.isPending,
    leaving: leave.isPending,
    leaveOpen,
    setLeaveOpen,
    add,
    remove: (row: AccessRow) => updateDraft((current) => draftWithout(current, row.key)),
    restore: (row: AccessRow) => updateDraft((current) => draftWithRestored(savedAssignments, current, row.assignment)),
    setRole: (row: AccessRow, role: string) => updateDraft((current) => draftWithRole(current, row.key, role)),
    resolveConflict,
    retryRefresh: () => void refreshAfterConflict(),
    cancel: () => {
      if (!access.data) return;
      setEditing(startedFrom(access.data));
      setAnnouncement(t("resourceAccess.cancelled"));
    },
    save: () =>
      save.mutate({
        id: resourceId,
        data: { assignments: draft.map(({ grantee, role }) => ({ granteeKey: grantee.key, role })) },
        headers: { "If-Match": `"${base?.version ?? -1}"` },
      }),
    // Per-call callbacks stop when this resource session unmounts.
    leave: () => leave.mutate({ id: resourceId }, { onSuccess: () => onLeave?.() }),
  };
}
