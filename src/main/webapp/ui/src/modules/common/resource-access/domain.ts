import type { ResourceAccessAssignmentDocument } from "@/modules/common/api/v2/generated/models/resourceAccessAssignmentDocument";
import type { ResourceAccessDocument } from "@/modules/common/api/v2/generated/models/resourceAccessDocument";
import type { ResourceGranteeKind } from "@/modules/common/api/v2/generated/models/resourceGranteeKind";

function assignmentDocument({ role, grantee }: ResourceAccessAssignmentDocument) {
  const { id, available, kind } = grantee;
  if (!(typeof id === "string" || typeof id === "number" || (id === null && !available && kind !== "AUDIENCE"))) {
    throw new Error("Only unavailable users and groups may omit their current identifier.");
  }
  return { role, grantee: { ...grantee, id } };
}

/** Establishes the grantee identifiers needed to edit an access document and enforce safe removal. */
export function accessDocument(document: ResourceAccessDocument) {
  return { ...document, assignments: document.assignments.map(assignmentDocument) };
}
export type AccessDocument = ReturnType<typeof accessDocument>;
export type ResourceAccessAssignment = AccessDocument["assignments"][number];
export type ResourceGrantee = ResourceAccessAssignment["grantee"];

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
