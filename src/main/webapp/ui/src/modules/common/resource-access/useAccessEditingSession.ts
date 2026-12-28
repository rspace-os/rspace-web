import { getInput, insert, remove, reset, setInput, useForm } from "@formisch/react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { ResourceGranteeDirectoryEntry } from "@/modules/common/api/v2/generated/models/resourceGranteeDirectoryEntry";
import { type AccessMergeConflict, type AccessRow, draftWithRestored, mergeAccessDraft } from "./accessRows";
import type { AccessDocument, ResourceAccessAdapter, ResourceAccessAssignment, ResourceGrantee } from "./domain";
import { accessDocument } from "./domain";
import type { AccessMutationFactories, AccessReplacementVariables, AccessResource } from "./resourceAccess";

/** The server's cap on user and group assignments per resource; the audience row does not count. */
export const NAMED_ASSIGNMENT_LIMIT = 100;

/** The working draft. Items are objects, so a single role can be set by path. */
const draftSchema = v.object({
  assignments: v.array(v.object({ grantee: v.custom<ResourceGrantee>(() => true), role: v.string() })),
});

/**
 * The saved document a draft started from, kept so a dirty draft stays paired with its version. The draft itself
 * lives in the form. `recovery` follows a stale save: fetching the latest document, that fetch failing, then any
 * conflicts waiting for a choice.
 */
type Pinned = {
  base: AccessDocument;
  conflicts: readonly AccessMergeConflict[];
  recovery: "none" | "refreshing" | "failed" | "resolving";
};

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
  const form = useForm({ schema: draftSchema, initialInput: { assignments: [] } });
  // Every write to the form supplies whole assignments (grantee and role), so its partial input type never holds
  // a partial item.
  const readDraft = () => getInput(form, { path: ["assignments"] }) as ResourceAccessAssignment[];
  const [pinned, setPinned] = useState<Pinned | null>(null);
  // A dirty draft, or one in conflict recovery, stays pinned to the version it started from; a clean draft follows
  // the latest document, so refetches are adopted without copying them into the form. Dirty compares roles by
  // grantee key: Formisch's own isDirty compares by reference and position, so it is never read here.
  const pinnedDraft = pinned ? readDraft() : [];
  const pinnedDirty = pinned !== null && !sameDraft(pinnedDraft, pinned.base.assignments);
  const effectivelyPinned = pinned !== null && (pinned.recovery !== "none" || pinnedDirty);
  const { base, draft, conflicts, recovery } =
    pinned && effectivelyPinned
      ? { ...pinned, draft: pinnedDraft }
      : {
          base: access.data,
          draft: access.data?.assignments ?? [],
          conflicts: [] as readonly AccessMergeConflict[],
          recovery: "none" as const,
        };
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
  const dirty = !effectiveReadOnly && effectivelyPinned && pinnedDirty;
  const savedAssignments = base?.assignments ?? access.data?.assignments ?? [];
  const caller = access.data?.caller;
  const canManage = !effectiveReadOnly && caller?.capabilities.canManageAssignments === true;
  const ownerCount = draft.filter(({ role }) => role === adapter.ownerRole).length;
  const namedAssignmentCount = draft.filter(({ grantee }) => grantee.kind !== "AUDIENCE").length;

  const refreshAfterConflict = async (original = base?.assignments ?? [], local = draft) => {
    setPinned((current) => current && { ...current, recovery: "refreshing" });
    const latest = await access.refetch();
    if (latest.isSuccess && latest.data) {
      const merged = mergeAccessDraft(original, local, latest.data.assignments);
      setInput(form, { path: ["assignments"], input: merged.draft });
      setPinned({
        base: latest.data,
        conflicts: merged.conflicts,
        recovery: merged.conflicts.length > 0 ? "resolving" : "none",
      });
      setAnnouncement(
        merged.conflicts.length > 0
          ? t("resourceAccess.conflictCount", { count: merged.conflicts.length })
          : t("resourceAccess.conflictMerged"),
      );
    } else {
      setPinned((current) => current && { ...current, recovery: "failed" });
      setAnnouncement(t("resourceAccess.conflictRefreshError"));
    }
  };

  const saveOptions = mutationOptions.replaceAccess(queryClient, {
    mutation: {
      onSuccess: (document) => {
        queryClient.setQueryData(queryKey, document);
        // Unpinned, the editor shows the saved document; the next edit loads it into the form.
        setPinned(null);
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

  /**
   * Applies one change to the draft. A draft that is not pinned first loads the displayed (latest) document into
   * the form, so `apply` must look rows up in the live draft it is given, never in this render's `draft`.
   */
  const edit = (apply: (live: ResourceAccessAssignment[]) => void) => {
    if (!base) return;
    if (!effectivelyPinned) {
      reset(form, { initialInput: { assignments: [...base.assignments] } });
      setPinned({ base, conflicts: [], recovery: "none" });
    }
    apply(readDraft());
    if (save.isSuccess && !sameDraft(readDraft(), base.assignments)) {
      save.reset();
      setAnnouncement(t("resourceAccess.unsavedChanges"));
    }
  };
  const editRow = (row: AccessRow, apply: (index: number) => void) =>
    edit((live) => {
      const index = live.findIndex(({ grantee }) => grantee.key === row.key);
      if (index >= 0) apply(index);
    });

  const add = (grantee: ResourceGranteeDirectoryEntry) => {
    if (grantee.kind !== "AUDIENCE" && namedAssignmentCount >= NAMED_ASSIGNMENT_LIMIT) {
      setAnnouncement(t("resourceAccess.assignmentLimitError", { limit: NAMED_ASSIGNMENT_LIMIT }));
      return;
    }
    const role = adapter.roles.find(
      ({ key, allowedGranteeKinds }) => key === adapter.defaultRole && allowedGranteeKinds.includes(grantee.kind),
    );
    if (!role) return;
    edit(() =>
      insert(form, {
        path: ["assignments"],
        initialInput: {
          grantee: { ...grantee, available: true, effectiveRole: null, roleSources: [] },
          role: role.key,
        },
      }),
    );
    setAnnouncement(t("resourceAccess.stagedAdd", { name: grantee.name }));
  };

  const resolveConflict = (item: AccessMergeConflict, choice: "local" | "latest") => {
    const assignment = choice === "local" ? item.local : item.latest;
    const without = readDraft().filter(({ grantee }) => grantee.key !== item.key);
    setInput(form, { path: ["assignments"], input: assignment ? [...without, assignment] : without });
    setPinned((current) => {
      if (!current) return current;
      const remaining = current.conflicts.filter(({ key }) => key !== item.key);
      // Resolving the last conflict ends recovery, so later refetches are adopted again.
      return { ...current, conflicts: remaining, recovery: remaining.length > 0 ? "resolving" : "none" };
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
    remove: (row: AccessRow) => editRow(row, (index) => remove(form, { path: ["assignments"], at: index })),
    restore: (row: AccessRow) =>
      edit((live) =>
        setInput(form, { path: ["assignments"], input: draftWithRestored(savedAssignments, live, row.assignment) }),
      ),
    setRole: (row: AccessRow, role: string) =>
      editRow(row, (index) => setInput(form, { path: ["assignments", index, "role"], input: role })),
    resolveConflict,
    retryRefresh: () => void refreshAfterConflict(),
    cancel: () => {
      if (!access.data) return;
      // Unpinned, the editor shows the latest document; the next edit loads it into the form.
      setPinned(null);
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
