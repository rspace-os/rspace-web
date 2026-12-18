import { expect } from "@playwright/test";
import { DocumentsClient } from "@/__tests__/e2e/api/clients/DocumentsClient";
import { ShareClient } from "@/__tests__/e2e/api/clients/ShareClient";
import { createDynamicUser } from "@/__tests__/e2e/createDynamicUser";
import { test } from "@/__tests__/e2e/fixtures/flows";
import { DYNAMIC_USER_PASSWORD, uniqueName } from "@/__tests__/e2e/testData";

test.describe("Notifications", () => {
  test("As a group member, I am notified when a colleague shares, and then deletes, a document", async ({
    apiContext,
    clientSysadmin,
    flowMessagingSession,
  }) => {
    const pi = await createDynamicUser(clientSysadmin, "ROLE_PI", "e2eNotifPi");
    const owner = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eNotifOwner");
    const colleague = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eNotifColleague");
    const group = await clientSysadmin.createGroup({
      displayName: uniqueName("e2eNotifGroup"),
      type: "LAB_GROUP",
      users: [
        { username: pi.username, roleInGroup: "PI" },
        { username: owner.username, roleInGroup: "DEFAULT" },
        { username: colleague.username, roleInGroup: "DEFAULT" },
      ],
    });
    const docName = uniqueName("e2eNotifDoc");
    const ownerDocuments = new DocumentsClient(apiContext, owner.apiKey);
    const doc = await ownerDocuments.create({ name: docName });
    await new ShareClient(apiContext, owner.apiKey).shareWithGroup([doc.id], group.id, "READ");

    const piSession = await flowMessagingSession(pi.username, DYNAMIC_USER_PASSWORD);
    await piSession.notifications.open();
    const shared = piSession.notifications.row(`${docName} shared by ${owner.username}`);
    await expect(shared).toBeVisible();
    await shared.getByRole("link", { name: `${docName} (${doc.globalId})` }).click();
    await piSession.document.isLoaded();
    await expect(piSession.document.header.name).toHaveText(docName);

    await ownerDocuments.deleteById(doc.id);

    await piSession.workspace.open();
    await piSession.notifications.open();
    await expect(piSession.notifications.row(`${owner.username} deleted '${docName}'`)).toBeVisible();

    const colleagueSession = await flowMessagingSession(colleague.username, DYNAMIC_USER_PASSWORD);
    await colleagueSession.notifications.open();
    await expect(colleagueSession.notifications.row(`${owner.username} stopped sharing ${docName}`)).toBeVisible();
    await colleagueSession.notifications.deleteAll();

    await colleagueSession.workspace.open();
    await colleagueSession.notifications.open();
    await expect(colleagueSession.notifications.emptyState).toBeVisible();
  });

  test("As a document owner, I am notified when a colleague I shared it with individually edits it", async ({
    apiContext,
    clientSysadmin,
    flowMessagingSession,
  }) => {
    const pi = await createDynamicUser(clientSysadmin, "ROLE_PI", "e2eNotifPi");
    const owner = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eNotifOwner");
    const sharee = await createDynamicUser(clientSysadmin, "ROLE_USER", "e2eNotifSharee");
    await clientSysadmin.createGroup({
      displayName: uniqueName("e2eNotifGroup"),
      type: "LAB_GROUP",
      users: [
        { username: pi.username, roleInGroup: "PI" },
        { username: owner.username, roleInGroup: "DEFAULT" },
        { username: sharee.username, roleInGroup: "DEFAULT" },
      ],
    });
    const docName = uniqueName("e2eNotifEditDoc");
    const doc = await new DocumentsClient(apiContext, owner.apiKey).create({ name: docName });
    await new ShareClient(apiContext, owner.apiKey).shareWithUser([doc.id], sharee.id, "EDIT");

    const shareeSession = await flowMessagingSession(sharee.username, DYNAMIC_USER_PASSWORD);
    const document = await shareeSession.workspace.openDocument(doc.id);
    const field = await document.editField("", 0);
    await field.typeAtEnd("Edited by the sharee");
    await field.saveAndFinishEditing();

    const ownerSession = await flowMessagingSession(owner.username, DYNAMIC_USER_PASSWORD);
    await ownerSession.notifications.waitForBadgeCountInUI(1);
    await expect.poll(() => ownerSession.notifications.getBadgeCount()).toBe(1);
    await ownerSession.notifications.open();
    await expect(ownerSession.notifications.row(`${docName} edited by ${sharee.username}`)).toBeVisible();
  });
});
