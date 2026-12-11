import { useState } from "react";
import { useTranslation } from "react-i18next";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { TooltipProvider } from "@/modules/common/ui/tooltip";
import {
  AccessAssignmentList,
  AccessEditorSkeleton,
  type AccessRowControls,
  AccessSaveBar,
  AccessStatus,
  AddGranteeBar,
  ConflictRecoveryAlert,
  InheritedAccessNotice,
  LeaveAccessDialog,
  OwnerInvariantAlert,
} from "./AccessEditorSections";
import {
  type AccessRowPolicy,
  actionBlockedReason,
  filterAccessRows,
  manageBlockedReason,
  rolesFor,
} from "./accessRowPolicy";
import { buildAccessRows } from "./accessRows";
import type { ResourceAccessAdapter } from "./domain";
import type { AccessMutationFactories, AccessResource } from "./resourceAccess";
import { NAMED_ASSIGNMENT_LIMIT, useAccessEditingSession } from "./useAccessEditingSession";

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
  const session = useAccessEditingSession({ resource, mutationOptions, resourceId, adapter, readOnly, onLeave });
  const [assignmentSearch, setAssignmentSearch] = useState("");

  if (session.access.isPending) return <AccessEditorSkeleton />;
  const { caller } = session;
  if (session.denied || !caller) return <p role="alert">{t("resourceAccess.loadError")}</p>;

  const { inherited, canManage, draft, recovery } = session;
  const roleLabel = (roleKey: string) =>
    adapter.roles.find(({ key }) => key === roleKey)?.label ?? t("resourceAccess.unknownRole");
  const ownerLabel = roleLabel(adapter.ownerRole);
  const policy: AccessRowPolicy = {
    canManage,
    canManageOwners: caller.capabilities.canManageOwners,
    canLeave: caller.capabilities.canLeave,
    ownerRole: adapter.ownerRole,
    ownerCount: session.ownerCount,
  };
  const controls: AccessRowControls = {
    readOnly: session.effectiveReadOnly,
    leaveLabel: adapter.leaveLabel,
    ownerLabel,
    roleLabel,
    rolesFor: (row) => rolesFor(row, adapter.roles, policy),
    manageBlockedReason: (row) => manageBlockedReason(row, policy),
    actionBlockedReason: (row) => actionBlockedReason(row, policy),
    onRoleChange: session.setRole,
    onRemove: session.remove,
    onRestore: session.restore,
    onLeave: () => session.setLeaveOpen(true),
  };
  const rows = buildAccessRows(session.savedAssignments, draft, caller.granteeKey, i18n.resolvedLanguage);
  const invariantBroken = !inherited && session.ownerCount === 0;

  return (
    <TooltipProvider>
      <fieldset disabled={session.busy} className="min-w-0 space-y-4 overflow-x-clip">
        <DirtyNavigationGuard dirty={session.dirty} />
        {inherited ? <InheritedAccessNotice source={inheritedResource} /> : null}
        {canManage ? (
          <AddGranteeBar
            resource={resource}
            resourceId={resourceId}
            assignedKeys={new Set(draft.map(({ grantee }) => grantee.key))}
            count={session.namedAssignmentCount}
            limit={NAMED_ASSIGNMENT_LIMIT}
            onPick={session.add}
          />
        ) : null}
        {!inherited || session.savedAssignments.length > 0 ? (
          <AccessAssignmentList
            rows={filterAccessRows(rows, assignmentSearch, i18n.resolvedLanguage)}
            search={assignmentSearch}
            onSearchChange={setAssignmentSearch}
            controls={controls}
          />
        ) : null}
        {invariantBroken ? <OwnerInvariantAlert ownerLabel={ownerLabel} /> : null}
        {recovery !== "none" ? (
          <ConflictRecoveryAlert
            recovery={recovery}
            conflicts={session.conflicts}
            onRetry={session.retryRefresh}
            onResolve={session.resolveConflict}
          />
        ) : null}
        {canManage ? (
          <AccessSaveBar
            dirty={session.dirty}
            busy={session.busy}
            saving={session.saving}
            saveBlocked={invariantBroken || recovery !== "none"}
            onCancel={session.cancel}
            onSave={session.save}
          />
        ) : null}
        <AccessStatus statusRef={session.statusRef} saving={session.saving} announcement={session.announcement} />
        <LeaveAccessDialog
          open={session.leaveOpen}
          onOpenChange={session.setLeaveOpen}
          leaving={session.leaving}
          leaveLabel={adapter.leaveLabel}
          onConfirm={session.leave}
        />
      </fieldset>
    </TooltipProvider>
  );
}
