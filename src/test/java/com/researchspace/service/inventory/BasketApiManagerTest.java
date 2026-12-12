package com.researchspace.service.inventory;

import static com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption.DELETED_ONLY;
import static com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption.EXCLUDE;
import static com.axiope.search.InventorySearchConfig.InventorySearchType.ALL;
import static com.axiope.search.InventorySearchConfig.InventorySearchType.SUBSAMPLE;
import static com.axiope.search.SearchUtils.ORDER_BY_NAME;
import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static com.researchspace.core.util.SortOrder.ASC;
import static com.researchspace.core.util.SortOrder.DESC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.researchspace.Constants;
import com.researchspace.api.v1.model.ApiBasket;
import com.researchspace.api.v1.model.ApiBasketInfo;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.BindException;

public class BasketApiManagerTest extends SpringTransactionalTest {

  private @Autowired InventoryPermissionUtils invPermissionUtils;

  @Test
  public void testBasicBasketOperations() throws BindException {

    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(user);

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(user);
    ApiSubSample basicSubSample = basicSample.getSubSamples().get(0);

    List<ApiBasketInfo> userBaskets = basketApiMgr.getBasketsForUser(user);
    assertThat(userBaskets).isEmpty();

    // create the basket
    ApiBasket createdBasket =
        basketApiMgr.createNewBasket("test basket", List.of(basicSubSample.getGlobalId()), user);
    assertNotNull(createdBasket.getId());
    assertEquals("test basket", createdBasket.getName());
    assertEquals(1, createdBasket.getItemCount());

    // rename the basket
    ApiBasket basketUpdate = new ApiBasket();
    basketUpdate.setId(createdBasket.getId());
    basketUpdate.setName("test basket renamed");
    basketApiMgr.updateApiBasket(basketUpdate, user);

    // check created & renamed
    userBaskets = basketApiMgr.getBasketsForUser(user);
    assertThat(userBaskets).hasSize(1);
    assertEquals("test basket renamed", userBaskets.get(0).getName());

    // add an item (items already in basket are skipped)
    ApiBasket updatedBasket =
        basketApiMgr.addItemsToBasket(
            createdBasket.getId(),
            List.of(basicSample.getGlobalId(), basicSubSample.getGlobalId()),
            user);
    assertEquals(2, updatedBasket.getItemCount());
    assertEquals(basicSubSample.getGlobalId(), updatedBasket.getItems().get(0).getGlobalId());
    assertEquals(basicSample.getGlobalId(), updatedBasket.getItems().get(1).getGlobalId());

    // remove one of the items
    updatedBasket =
        basketApiMgr.removeItemsFromBasket(
            createdBasket.getId(), List.of(basicSubSample.getGlobalId()), user);
    assertEquals(1, updatedBasket.getItemCount());
    assertEquals(basicSample.getGlobalId(), updatedBasket.getItems().get(0).getGlobalId());

    // delete the basket
    basketApiMgr.deleteBasketById(createdBasket.getId(), user);
    userBaskets = basketApiMgr.getBasketsForUser(user);
    assertThat(userBaskets).isEmpty();
  }

  @Test
  public void checkLimitedReadBasketActions() {

    // create a test user who will own and share items
    User testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser);

    // create a pi and other user
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);

    // groupA with pi and test user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);
    // groupB with pi and other user
    Group groupB = createGroup("groupB", piUser);
    addUsersToGroup(piUser, groupB, otherUser);

    // create a container shared with groupB, a group-owned subcontainer in that container, and
    // group-owned sample with subsample in that container
    ApiContainer apiContainer = createBasicContainerForUser(testUser, "c1", List.of(groupB));
    ApiContainer apiSubContainer = createBasicContainerForUser(testUser, "c2");
    moveContainerIntoListContainer(apiSubContainer.getId(), apiContainer.getId(), testUser);
    ApiSampleWithFullSubSamples apiSample = createComplexSampleForUser(testUser);
    ApiSubSample apiSubSample = apiSample.getSubSamples().get(0);
    moveSubSampleIntoListContainer(apiSubSample.getId(), apiContainer.getId(), testUser);

    // other user should have full access to container and limited access to
    // subcontainer/subsample/sample
    // testUser should now have limited view permission to the items
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiContainer.getOid(), otherUser));
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(apiContainer.getOid(), otherUser));
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiSubContainer.getOid(), otherUser));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(apiSubContainer.getOid(), otherUser));
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(apiSample.getOid(), otherUser));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(apiSample.getOid(), otherUser));
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiSubSample.getOid(), otherUser));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(apiSubSample.getOid(), otherUser));

    // other user should be able to create a basket with all the items
    ApiBasket createdBasket =
        basketApiMgr.createNewBasket(
            "test basket",
            List.of(
                apiContainer.getGlobalId(),
                apiSubContainer.getGlobalId(),
                apiSample.getGlobalId(),
                apiSubSample.getGlobalId()),
            otherUser);
    assertNotNull(createdBasket.getId());
    assertEquals("test basket", createdBasket.getName());
    assertEquals(4, createdBasket.getItemCount());
    // basket listing should show items in full/limited-view mode
    List<ApiInventoryRecordInfo> itemsFromCreatedBasket = createdBasket.getItems();
    ApiInventoryRecordInfo apiContainerFromBasket = itemsFromCreatedBasket.get(0);
    assertEquals(apiContainer.getGlobalId(), apiContainerFromBasket.getGlobalId());
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.READ, ApiInventoryRecordPermittedAction.UPDATE),
        apiContainerFromBasket.getPermittedActions());
    assertNotNull(apiContainerFromBasket.getCreatedBy()); // available in full view
    ApiInventoryRecordInfo apiSubContainerFromBasket = itemsFromCreatedBasket.get(1);
    assertEquals(apiSubContainer.getGlobalId(), apiSubContainerFromBasket.getGlobalId());
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.LIMITED_READ),
        apiSubContainerFromBasket.getPermittedActions());
    assertNull(apiSubContainerFromBasket.getCreatedBy()); // not available in limited view
    ApiInventoryRecordInfo apiSampleFromBasket = itemsFromCreatedBasket.get(2);
    assertEquals(apiSample.getGlobalId(), apiSampleFromBasket.getGlobalId());
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.LIMITED_READ),
        apiSampleFromBasket.getPermittedActions());
    assertNull(apiSampleFromBasket.getCreatedBy());
    ApiInventoryRecordInfo apiSubSampleFromBasket = itemsFromCreatedBasket.get(3);
    assertEquals(apiSubSample.getGlobalId(), apiSubSampleFromBasket.getGlobalId());
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.LIMITED_READ),
        apiSubSampleFromBasket.getPermittedActions());
    assertNull(apiSubSampleFromBasket.getCreatedBy());
  }

  @Test
  public void checkPublicViewBasketActions() {

    // create a test user who will own and share items
    User testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser, otherUser);

    // create a container shared with groupB, a group-owned subcontainer in that container, and
    // group-owned sample with subsample in that container
    ApiContainer apiContainer = createBasicContainerForUser(testUser, "c1", null);
    ApiSampleWithFullSubSamples apiSample = createComplexSampleForUser(testUser);
    ApiSubSample apiSubSample = apiSample.getSubSamples().get(0);

    // other user should have no access to items
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiContainer.getOid(), otherUser));
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(apiSample.getOid(), otherUser));
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiSubSample.getOid(), otherUser));

    // other user should be able to create a basket with all the items
    ApiBasket createdBasket =
        basketApiMgr.createNewBasket(
            "test basket",
            List.of(
                apiContainer.getGlobalId(), apiSample.getGlobalId(), apiSubSample.getGlobalId()),
            otherUser);
    assertNotNull(createdBasket.getId());
    assertEquals("test basket", createdBasket.getName());
    assertEquals(3, createdBasket.getItemCount());
    // basket listing should show items in public-view mode
    List<ApiInventoryRecordInfo> itemsFromCreatedBasket = createdBasket.getItems();
    ApiInventoryRecordInfo apiContainerFromBasket = itemsFromCreatedBasket.get(0);
    assertEquals(apiContainer.getGlobalId(), apiContainerFromBasket.getGlobalId());
    assertTrue(apiContainerFromBasket.isClearedForPublicView());

    // should be able to remove items too
    ApiBasket updatedBasket =
        basketApiMgr.removeItemsFromBasket(
            createdBasket.getId(), List.of(apiContainer.getGlobalId()), otherUser);
    assertEquals(2, updatedBasket.getItemCount());
  }

  @Test
  public void basketPageConvertsOnlyPageItems() {
    User testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User basketOwner = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser, piUser, basketOwner);
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);
    Group groupB = createGroup("groupB", piUser);
    addUsersToGroup(piUser, groupB, basketOwner);

    // basketOwner gets full access to the shared container and limited access to the subsample
    ApiContainer sharedContainer = createBasicContainerForUser(testUser, "c1", List.of(groupB));
    ApiSampleWithFullSubSamples sample = createComplexSampleForUser(testUser);
    ApiSubSample limitedSubSample = sample.getSubSamples().get(0);
    moveSubSampleIntoListContainer(limitedSubSample.getId(), sharedContainer.getId(), testUser);

    List<String> itemIds = new ArrayList<>();
    itemIds.add(limitedSubSample.getGlobalId());
    itemIds.add(sharedContainer.getGlobalId());
    createMultipleSamplesForUser("bulk", 58, basketOwner)
        .forEach(created -> itemIds.add(created.getGlobalId()));
    ApiBasket basket = basketApiMgr.createNewBasket("big basket", itemIds, basketOwner);
    assertEquals(60, basket.getItemCount());
    PaginationCriteria<InventoryRecord> pgCrit =
        PaginationCriteria.createForClass(InventoryRecord.class, null, "ASC", 0L, 10);

    ApiInventorySearchResult page;
    // top-level conversions only: converting a container also converts its content
    List<String> convertedIds = new ArrayList<>();
    int[] conversionDepth = {0};
    try (MockedStatic<ApiInventoryRecordInfo> conversions =
        mockStatic(
            ApiInventoryRecordInfo.class,
            invocation -> {
              if (!invocation.getMethod().getName().equals("fromInventoryRecord")) {
                return invocation.callRealMethod();
              }
              if (conversionDepth[0] == 0) {
                convertedIds.add(invocation.<InventoryRecord>getArgument(0).getGlobalIdentifier());
              }
              conversionDepth[0]++;
              try {
                return invocation.callRealMethod();
              } finally {
                conversionDepth[0]--;
              }
            })) {
      page =
          basketApiMgr.searchForBasketContent(
              basket.getId(),
              null,
              InventorySearchType.ALL,
              InventorySearchDeletedOption.EXCLUDE,
              pgCrit,
              basketOwner);
    }
    assertEquals(itemIds.subList(0, 10), convertedIds);

    assertEquals(60, page.getTotalHits());
    assertEquals(itemIds.subList(0, 10), globalIds(page));
    ApiInventoryRecordInfo limitedItem = page.getRecords().get(0);
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.LIMITED_READ), limitedItem.getPermittedActions());
    assertNull(limitedItem.getCreatedBy());
    ApiInventoryRecordInfo sharedItem = page.getRecords().get(1);
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.READ, ApiInventoryRecordPermittedAction.UPDATE),
        sharedItem.getPermittedActions());
    assertNotNull(sharedItem.getCreatedBy());
  }

  @Test
  public void searchForBasketContentParity() {
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(user, otherUser);

    // indexes 0 to 7: delta, deltaSub, alpha, alphaSub, charlie, charlieSub, bravo, bravoSub
    List<String> itemIds = new ArrayList<>();
    for (String name : List.of("delta", "alpha", "charlie", "bravo")) {
      ApiSampleWithFullSubSamples sample = createBasicSampleForUser(user, name, name + "Sub", null);
      itemIds.add(sample.getGlobalId());
      itemIds.add(sample.getSubSamples().get(0).getGlobalId());
    }
    itemIds.add(createBasicContainerForUser(user, "echo").getGlobalId()); // 8
    ApiSampleWithFullSubSamples withDeletedSub = createBasicSampleForUser(user, "foxtrot");
    ApiSubSample deletedSub = withDeletedSub.getSubSamples().get(0);
    subSampleApiMgr.markSubSampleAsDeleted(deletedSub.getId(), user, false);
    itemIds.add(withDeletedSub.getGlobalId()); // 9
    itemIds.add(deletedSub.getGlobalId()); // 10, deleted
    itemIds.add(createBasicSampleForUser(otherUser, "golf").getGlobalId()); // 11, other owner
    ApiBasket basket = basketApiMgr.createNewBasket("mixed basket", itemIds, user);
    assertEquals(12, basket.getItemCount());

    // expected pages as returned on main before RSDEV-1750, page size 5
    BasketPageAsserter pages = new BasketPageAsserter(basket.getId(), itemIds, user);
    pages.assertPage(List.of(0, 1, 2, 3, 4), 11, ALL, null, EXCLUDE, null, ASC, 0);
    pages.assertPage(List.of(5, 6, 7, 8, 9), 11, ALL, null, EXCLUDE, null, ASC, 1);
    pages.assertPage(List.of(0, 1, 2, 3, 4), 11, ALL, null, EXCLUDE, null, ASC, 9);
    pages.assertPage(List.of(11, 9, 8, 1, 0), 11, ALL, null, EXCLUDE, ORDER_BY_NAME, DESC, 0);
    pages.assertPage(List.of(1, 3, 5, 7), 4, SUBSAMPLE, null, EXCLUDE, null, ASC, 0);
    pages.assertPage(List.of(11), 1, ALL, otherUser.getUsername(), EXCLUDE, null, ASC, 0);
    pages.assertPage(List.of(10), 1, ALL, null, DELETED_ONLY, null, ASC, 0);
  }

  private class BasketPageAsserter {
    private final Long basketId;
    private final List<String> itemIds;
    private final User user;

    BasketPageAsserter(Long basketId, List<String> itemIds, User user) {
      this.basketId = basketId;
      this.itemIds = itemIds;
      this.user = user;
    }

    void assertPage(
        List<Integer> expectedIndexes,
        long expectedTotal,
        InventorySearchType type,
        String ownedBy,
        InventorySearchDeletedOption deleted,
        String orderBy,
        SortOrder sortOrder,
        long pageNumber) {
      PaginationCriteria<InventoryRecord> pgCrit =
          PaginationCriteria.createForClass(
              InventoryRecord.class, orderBy, sortOrder.name(), pageNumber, 5);
      ApiInventorySearchResult actual =
          basketApiMgr.searchForBasketContent(basketId, ownedBy, type, deleted, pgCrit, user);
      String combination =
          Stream.of(type, ownedBy, deleted, orderBy, sortOrder, pageNumber)
              .map(String::valueOf)
              .collect(Collectors.joining(","));
      List<String> expectedIds =
          expectedIndexes.stream().map(itemIds::get).collect(Collectors.toList());
      assertEquals(expectedIds, globalIds(actual), combination);
      assertEquals(expectedTotal, actual.getTotalHits(), combination);
      assertEquals(pageNumber, actual.getPageNumber().longValue(), combination);
    }
  }

  private static List<String> globalIds(ApiInventorySearchResult result) {
    return result.getRecords().stream()
        .map(ApiInventoryRecordInfo::getGlobalId)
        .collect(Collectors.toList());
  }
}
