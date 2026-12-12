import { expect } from "@playwright/test";
import type { SysadminClient } from "@/__tests__/e2e/api/clients/SysadminClient";
import { createDynamicUser, type DynamicUser } from "@/__tests__/e2e/createDynamicUser";
import type { SelfServicePiActor, UserSession } from "@/__tests__/e2e/fixtures/flows";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { tags } from "@/__tests__/e2e/tags";
import { DYNAMIC_USER_PASSWORD, uniqueName } from "@/__tests__/e2e/testData";

function collaborationGroupName(originator: SelfServicePiActor, recipient: SelfServicePiActor): string {
  return `${originator.lastName}-${recipient.lastName}-collabGroup`;
}

async function giveOwnLabGroup(pi: SelfServicePiActor, namePrefix: string): Promise<void> {
  await pi.selfServiceLabGroup.open();
  await pi.selfServiceLabGroup.createGroup(uniqueName(namePrefix));
}

async function createCollaborationGroup(
  piA: SelfServicePiActor,
  piB: SelfServicePiActor,
): Promise<{ groupId: number; groupName: string }> {
  await giveOwnLabGroup(piA, "e2eCollabPiA");
  await giveOwnLabGroup(piB, "e2eCollabPiB");

  await piA.groupDetails.requestCollaborationGroup(piB.username);

  await piB.workspace.open();
  const messages = await piB.workspace.openReceivedMessages();
  await messages.acceptFirstRequest();
  await messages.close();

  const groupName = collaborationGroupName(piA, piB);
  const groupId = await piB.directory.findGroupIdForUser(piB.username, groupName);
  return { groupId, groupName };
}

const PI_A_LAST_NAME = "e2eCollabPiA";
const PI_B_LAST_NAME = "e2eCollabPiB";

/** Two PIs whose API-made lab groups hold the given members join a Collaboration Group, as piB sees it. */
async function createCollaborationGroupFromLabGroups(
  clientSysadmin: SysadminClient,
  flowUserSession: (username: string, password: string) => Promise<UserSession>,
  members: { labA: DynamicUser[]; labB: DynamicUser[] },
) {
  const piA = await createDynamicUser(clientSysadmin, "ROLE_PI", "e2eCollabPiA", PI_A_LAST_NAME);
  const piB = await createDynamicUser(clientSysadmin, "ROLE_PI", "e2eCollabPiB", PI_B_LAST_NAME);
  const labGroup = (pi: DynamicUser, labMembers: DynamicUser[]) =>
    clientSysadmin.createGroup({
      displayName: uniqueName("e2eCollabLab"),
      type: "LAB_GROUP",
      users: [
        { username: pi.username, roleInGroup: "PI" },
        ...labMembers.map(({ username }) => ({ username, roleInGroup: "DEFAULT" as const })),
      ],
    });
  const labA = await labGroup(piA, members.labA);
  await labGroup(piB, members.labB);

  const piASession = await flowUserSession(piA.username, DYNAMIC_USER_PASSWORD);
  await piASession.groupDetails.openGroup(labA.id);
  await piASession.groupDetails.requestCollaborationGroup(piB.username);
  const piBSession = await flowUserSession(piB.username, DYNAMIC_USER_PASSWORD);
  const messages = await piBSession.workspace.openReceivedMessages();
  await messages.acceptFirstRequest();
  await messages.close();
  // RSpace names the group "<requester last name>-<recipient last name>-collabGroup".
  const groupId = await piBSession.directory.findGroupIdForUser(
    piB.username,
    `${PI_A_LAST_NAME}-${PI_B_LAST_NAME}-collabGroup`,
  );
  return { piA, piB, piBSession, groupId };
}

test.describe("Collaboration Group creation", { tag: tags.SYSTEM }, () => {
  test("As two PIs, we can create a Collaboration Group via a message request", async ({ flowSelfServicePi }) => {
    const piA = await flowSelfServicePi();
    const piB = await flowSelfServicePi();

    const { groupId, groupName } = await createCollaborationGroup(piA, piB);
    await piB.groupDetails.openGroup(groupId);

    await expect(piB.groupDetails.heading).toHaveText(`Collaboration Group: ${groupName}`);
    await expect(piB.groupDetails.memberRow(piA.username)).toContainText("PI");
    await expect(piB.groupDetails.memberRow(piB.username)).toContainText("PI");
  });

  test("As a PI, I can invite another PI to an existing Collaboration Group", async ({ flowSelfServicePi }) => {
    const piA = await flowSelfServicePi();
    const piB = await flowSelfServicePi();
    const piC = await flowSelfServicePi();
    await giveOwnLabGroup(piC, "e2eCollabPiC");

    const { groupId } = await createCollaborationGroup(piA, piB);

    await piA.groupDetails.openGroup(groupId);
    await piA.groupDetails.inviteAnotherPiToCollaboration(piC.username);

    await piC.workspace.open();
    const messages = await piC.workspace.openReceivedMessages();
    await messages.acceptFirstRequest();
    await messages.close();

    await piA.groupDetails.openGroup(groupId);
    await expect(piA.groupDetails.memberRow(piC.username)).toContainText("PI");
  });

  test("As a PI, I can rename a Collaboration Group", async ({ flowSelfServicePi }) => {
    const piA = await flowSelfServicePi();
    const piB = await flowSelfServicePi();
    const { groupId } = await createCollaborationGroup(piA, piB);
    const renamedTo = uniqueName("e2eCollabGroupRenamed");

    await piA.groupDetails.openGroup(groupId);
    await piA.groupDetails.rename(renamedTo);

    await expect(piA.groupDetails.heading).toHaveText(`Collaboration Group: ${renamedTo}`);
  });

  test("As a PI, I can leave a Collaboration Group", async ({ flowSelfServicePi }) => {
    const piA = await flowSelfServicePi();
    const piB = await flowSelfServicePi();
    const { groupId } = await createCollaborationGroup(piA, piB);

    await piB.groupDetails.openGroup(groupId);
    await piB.groupDetails.leaveCollaboration();

    await piA.groupDetails.openGroup(groupId);
    await expect(piA.groupDetails.memberRow(piB.username)).toHaveCount(0);
  });

  test("As a PI, I see each invitable user once in a Collaboration Group's Invite dialog, and can filter them", async ({
    clientSysadmin,
    flowUserSession,
  }) => {
    // RSDEV-1468: a user in both PIs' lab groups used to be listed twice, which broke the filter.
    const sharedMember = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eCollabInvShared");
    const otherMember = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eCollabInvOther");
    const { piBSession, groupId } = await createCollaborationGroupFromLabGroups(clientSysadmin, flowUserSession, {
      labA: [sharedMember, otherMember],
      labB: [sharedMember],
    });

    await piBSession.groupDetails.openGroup(groupId);
    const invite = await piBSession.groupDetails.openInviteDialog();
    await expect(invite.availableUser(sharedMember.username)).toHaveCount(1);
    await expect(invite.availableUser(otherMember.username)).toHaveCount(1);

    await invite.filterAvailable(otherMember.username);
    await expect(invite.availableUsers).toHaveCount(1);
    await expect(invite.availableUser(otherMember.username)).toBeVisible();

    await invite.filterAvailable("zzzz-no-match");
    await expect(invite.availableUsers).toHaveCount(0);
  });

  test("As a Collaboration Group member I cannot change roles, but its PI can make me Lab Admin without lab-only options", async ({
    clientSysadmin,
    flowUserSession,
  }) => {
    const member = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eCollabRoleMember");
    const { piA, piBSession, groupId } = await createCollaborationGroupFromLabGroups(clientSysadmin, flowUserSession, {
      labA: [member],
      labB: [],
    });
    await piBSession.groupDetails.openGroup(groupId);
    await piBSession.groupDetails.inviteMember(member.username);
    const memberSession = await flowUserSession(member.username, DYNAMIC_USER_PASSWORD);
    const inbox = await memberSession.workspace.openReceivedMessages();
    await inbox.answerFirstRequest("COMPLETED");
    await inbox.close();

    // RSDEV-1411: only the group's PIs may change roles in a Collaboration Group.
    await memberSession.groupDetails.openGroup(groupId);
    await expect(memberSession.groupDetails.memberRow(member.username)).toContainText("User");
    await expect(memberSession.groupDetails.memberChangeRoleButton(member.username)).toHaveCount(0);
    await expect(memberSession.groupDetails.memberChangeRoleButton(piA.username)).toHaveCount(0);

    // RSDEV-1452/1420: view-all is a lab-group option, and promoting here used to end in an error.
    await piBSession.groupDetails.openGroup(groupId);
    const changeRole = await piBSession.groupDetails.openChangeRoleDialog(member.username);
    await changeRole.chooseLabAdmin();
    await expect(changeRole.viewAllOptions).toHaveCount(0);
    await changeRole.confirm();
    await expect(piBSession.groupDetails.memberRow(member.username)).toContainText("Lab Admin");
  });
});
