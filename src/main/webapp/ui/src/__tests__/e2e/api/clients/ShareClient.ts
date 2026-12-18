import { BaseApiClient } from "./BaseApiClient";

export type SharePermission = "READ" | "EDIT";

type SharingResult = {
  shareInfos: Array<{ id: number }>;
  failedShares: number[];
};

type ShareTarget = { id: number; permission: SharePermission };

export class ShareClient extends BaseApiClient {
  async shareWithGroup(itemIds: number[], groupId: number, permission: SharePermission): Promise<SharingResult> {
    return this.share(itemIds, { groups: [{ id: groupId, permission }], users: [] }, "shareItemsWithGroup");
  }

  async shareWithUser(itemIds: number[], userId: number, permission: SharePermission): Promise<SharingResult> {
    return this.share(itemIds, { groups: [], users: [{ id: userId, permission }] }, "shareItemsWithUser");
  }

  private async share(
    itemIds: number[],
    targets: { groups: ShareTarget[]; users: ShareTarget[] },
    action: string,
  ): Promise<SharingResult> {
    const result = await this.requestJson<SharingResult>("post", "/api/v1/share", {
      data: { itemsToShare: itemIds, ...targets },
      action,
    });
    if (result.failedShares.length > 0) {
      throw new Error(`${action} failed for item ids: ${result.failedShares.join(", ")}`);
    }
    return result;
  }
}
