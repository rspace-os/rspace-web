import type { Locator } from "@playwright/test";
import { AppHeader } from "@/__tests__/e2e/components/shared/AppHeader";
import { SendMessageDialogComponent } from "@/__tests__/e2e/components/shared/SendMessageDialogComponent";
import { AppriseAlertComponent } from "@/__tests__/e2e/components/system/AppriseAlertComponent";
import { ChangePiDialogComponent } from "@/__tests__/e2e/components/system/groups/ChangePiDialogComponent";
import { ChangeRoleDialogComponent } from "@/__tests__/e2e/components/system/groups/ChangeRoleDialogComponent";
import { GroupHeaderComponent } from "@/__tests__/e2e/components/system/groups/GroupHeaderComponent";
import { InviteMembersDialogComponent } from "@/__tests__/e2e/components/system/groups/InviteMembersDialogComponent";
import { RenameGroupDialogComponent } from "@/__tests__/e2e/components/system/groups/RenameGroupDialogComponent";
import { BasePage } from "@/__tests__/e2e/pageObjects/BasePage";

/** Group details/membership view. */
export class GroupDetailsPage extends BasePage {
  readonly path = "/groups/view";

  async openGroup(groupId: number): Promise<void> {
    await this.page.goto(`${this.path}/${groupId}`);
    await this.waitForLayoutToSettle();
  }

  /** The header and Profile card mount late and shift the page; a click during the shift is lost. */
  private async waitForLayoutToSettle(): Promise<void> {
    await new AppHeader(this.page).accountMenuButton.waitFor({ state: "visible" });
    const profileCardMount = this.page.locator("#groupEditBar");
    if ((await profileCardMount.count()) > 0) {
      await profileCardMount.locator('[data-test-id="profile-description"]').waitFor({ state: "visible" });
    }
  }

  get heading(): Locator {
    return this.page.getByRole("heading", { level: 2 });
  }

  get sharedFolderLink(): Locator {
    return this.page.getByRole("link").filter({ has: this.page.getByRole("img", { name: "Folder", exact: true }) });
  }

  get communityLink(): Locator {
    return this.page.getByRole("heading", { level: 3 }).filter({ hasText: "Community:" }).getByRole("link");
  }

  memberRow(username: string): Locator {
    return this.page.locator("#grpDetails").getByRole("row").filter({ hasText: username });
  }

  memberRole(username: string): Locator {
    return this.page.locator("#grpDetails").locator(`[data-test-id="roleInGroup_${username}"]`);
  }

  activityRow(fullName: string): Locator {
    return this.page.locator("#groupActivity").getByRole("row").filter({ hasText: fullName });
  }

  async rename(newName: string): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.page.getByRole("button", { name: "Rename", exact: true }).click();
    const dialog = new RenameGroupDialogComponent(this.page);
    await dialog.waitUntilVisible();
    await dialog.submit(newName);
    await this.heading.filter({ hasText: newName }).waitFor({ state: "visible" });
  }

  get changePiButton(): Locator {
    return this.page.getByRole("button", { name: "Change PI", exact: true });
  }

  async changePi(newPiFullName: string): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.changePiButton.click();
    const dialog = new ChangePiDialogComponent(this.page);
    await dialog.waitUntilVisible();
    await dialog.submit(newPiFullName);
    await this.page.waitForLoadState("load");
  }

  async clickChangePiExpectingNoCandidate(): Promise<AppriseAlertComponent> {
    await this.waitForLayoutToSettle();
    await this.changePiButton.click();
    const alert = new AppriseAlertComponent(this.page);
    await alert.waitUntilVisible();
    return alert;
  }

  get deleteGroupButton(): Locator {
    return this.page.getByRole("button", { name: "Delete Group", exact: true });
  }

  async deleteGroup(): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.deleteGroupButton.click();
    await this.page.getByRole("dialog", { name: "Confirm Deletion" }).getByRole("button", { name: "Confirm" }).click();
    await this.page.waitForURL((url) => url.pathname === "/userform");
  }

  async requestCollaborationGroup(withUsername: string): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.page.getByRole("button", { name: "Create Collaboration Group", exact: true }).click();
    const dialog = new SendMessageDialogComponent(this.page);
    await dialog.waitUntilVisible();
    await dialog.send({ to: withUsername });
  }

  async inviteAnotherPiToCollaboration(withUsername: string): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.page.getByRole("button", { name: "Invite a New PI", exact: true }).click();
    const dialog = new SendMessageDialogComponent(this.page);
    await dialog.waitUntilVisible();
    await dialog.send({ to: withUsername });
  }

  async inviteMember(username: string): Promise<void> {
    const dialog = await this.openInviteDialog();
    await dialog.invite(username);
  }

  async openInviteDialog(): Promise<InviteMembersDialogComponent> {
    await this.waitForLayoutToSettle();
    await this.page.getByRole("button", { name: "Invite", exact: true }).click();
    const dialog = new InviteMembersDialogComponent(this.page);
    await dialog.waitUntilVisible();
    return dialog;
  }

  async changeGroup(groupName: string): Promise<void> {
    const header = new GroupHeaderComponent(this.page);
    await header.changeGroup(groupName);
    await this.heading.waitFor({ state: "visible" });
  }

  async leaveGroup(): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.page.getByRole("button", { name: "Leave Group", exact: true }).click();
    const left = this.page.waitForResponse((res) => res.url().includes("/groups/admin/removeSelf/"));
    await this.page
      .getByRole("dialog", { name: "Confirm Leave Group" })
      .getByRole("button", { name: "Leave Group", exact: true })
      .click();
    const response = await left;
    if (!response.ok()) {
      throw new Error(`Leaving the group failed: ${response.status()} ${await response.text()}`);
    }
    // A refused leave still answers 200, with the reason in errorMsg and no data.
    const { data, errorMsg } = await response.json();
    if (data == null) throw new Error(`Leaving the group failed: ${JSON.stringify(errorMsg)}`);
  }

  async leaveCollaboration(): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.page.getByRole("button", { name: "Leave Collaboration", exact: true }).click();
    await this.page.waitForURL((url) => url.pathname === "/userform");
  }

  memberChangeRoleButton(username: string): Locator {
    return this.memberRow(username).getByRole("button", { name: "Change Role", exact: true });
  }

  memberRemoveButton(username: string): Locator {
    return this.memberRow(username).getByRole("button", { name: "Remove", exact: true });
  }

  homeFolderLink(username: string): Locator {
    return this.memberRow(username).getByRole("link", { name: "Go to User's Home Folder", exact: true });
  }

  async homeFolderId(username: string): Promise<number> {
    return this.folderId(this.homeFolderLink(username));
  }

  async sharedFolderId(): Promise<number> {
    return this.folderId(this.sharedFolderLink);
  }

  private async folderId(link: Locator): Promise<number> {
    const href = await link.getAttribute("href");
    if (!href) throw new Error("Group details has no folder destination.");
    const id = Number(new URL(href, this.page.url()).pathname.split("/").pop());
    if (!Number.isSafeInteger(id) || id <= 0) throw new Error(`Invalid folder destination: ${href}`);
    return id;
  }

  async removeMember(username: string): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.memberRemoveButton(username).click();
    await this.memberRow(username).waitFor({ state: "hidden" });
  }

  async makeMemberLabAdmin(username: string, canViewAllDocuments: boolean): Promise<void> {
    await this.changeMemberRole(username, (dialog) => dialog.makeLabAdmin(canViewAllDocuments));
  }

  async openChangeRoleDialog(username: string): Promise<ChangeRoleDialogComponent> {
    await this.waitForLayoutToSettle();
    await this.memberChangeRoleButton(username).click();
    const dialog = new ChangeRoleDialogComponent(this.page);
    await dialog.waitUntilVisible();
    return dialog;
  }

  async makeMemberUser(username: string): Promise<void> {
    await this.changeMemberRole(username, (dialog) => dialog.makeUser());
  }

  // viewGroupEditing.js reloads the page once the role change is saved.
  private async changeMemberRole(
    username: string,
    submit: (dialog: ChangeRoleDialogComponent) => Promise<void>,
  ): Promise<void> {
    const dialog = await this.openChangeRoleDialog(username);
    const saved = this.page.waitForResponse((res) => res.url().includes("/groups/ajax/admin/changeRole/"));
    const reloaded = this.page.waitForEvent("load");
    await submit(dialog);
    // The body can't be read: the success handler navigates away immediately. A validation error
    // shows an alert instead of reloading, so it surfaces as the reload wait timing out.
    const res = await saved;
    if (!res.ok()) {
      // No reload follows a failed save; settle the abandoned wait so it can't reject unhandled at teardown.
      reloaded.catch(() => undefined);
      throw new Error(`Changing ${username}'s role failed: ${res.status()}`);
    }
    await reloaded;
    await this.waitForLayoutToSettle();
  }

  get editProfileButton(): Locator {
    return this.page.getByRole("button", { name: "Edit profile settings", exact: true });
  }

  get piCanEditAllWorkCheckbox(): Locator {
    return this.page.getByRole("checkbox", { name: "PI can edit all work in this lab group.", exact: true });
  }

  async setPiCanEditAllWork(enabled: boolean): Promise<void> {
    await this.waitForLayoutToSettle();
    await this.editProfileButton.click();
    await this.piCanEditAllWorkCheckbox.setChecked(enabled);
    const saveButton = this.page.getByRole("button", { name: "Save", exact: true });
    await Promise.all([
      this.page.waitForResponse((res) => res.url().includes("/groups/editProfile/") && res.status() === 200),
      this.page.waitForResponse(
        (res) => res.url().includes("/groups/ajax/admin/changePiCanEditAll/") && res.status() === 200,
      ),
      saveButton.click(),
    ]);
    await saveButton.waitFor({ state: "hidden" });
  }
}
