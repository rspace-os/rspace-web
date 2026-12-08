package com.researchspace.service.inventory;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.axiope.search.SearchUtils;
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
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.ArrayList;
import java.util.Arrays;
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
    // counted by converted record, not by SQL: nested conversions (container content) repeat ids
    List<String> convertedIds = new ArrayList<>();
    try (MockedStatic<ApiInventoryRecordInfo> conversions =
        mockStatic(
            ApiInventoryRecordInfo.class,
            invocation -> {
              if (invocation.getMethod().getName().equals("fromInventoryRecord")) {
                convertedIds.add(invocation.<InventoryRecord>getArgument(0).getGlobalIdentifier());
              }
              return invocation.callRealMethod();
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
    assertThat(convertedIds)
        .containsAll(itemIds.subList(0, 10))
        .doesNotContainAnyElementsOf(itemIds.subList(10, 60));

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

    List<String> itemIds = new ArrayList<>();
    for (String name : List.of("delta", "alpha", "charlie", "bravo")) {
      ApiSampleWithFullSubSamples sample = createBasicSampleForUser(user, name, name + "Sub", null);
      itemIds.add(sample.getGlobalId());
      itemIds.add(sample.getSubSamples().get(0).getGlobalId());
    }
    itemIds.add(createBasicContainerForUser(user, "echo").getGlobalId());
    ApiSampleWithFullSubSamples withDeletedSub = createBasicSampleForUser(user, "foxtrot");
    ApiSubSample deletedSub = withDeletedSub.getSubSamples().get(0);
    subSampleApiMgr.markSubSampleAsDeleted(deletedSub.getId(), user, false);
    itemIds.add(withDeletedSub.getGlobalId());
    itemIds.add(deletedSub.getGlobalId());
    itemIds.add(createBasicSampleForUser(otherUser, "golf").getGlobalId());
    ApiBasket basket = basketApiMgr.createNewBasket("mixed basket", itemIds, user);
    assertEquals(12, basket.getItemCount());

    List<String> orderBys =
        Arrays.asList(
            null,
            SearchUtils.ORDER_BY_NAME,
            SearchUtils.ORDER_BY_TYPE,
            SearchUtils.ORDER_BY_GLOBAL_ID,
            SearchUtils.ORDER_BY_CREATION_DATE,
            SearchUtils.ORDER_BY_MODIFICATION_DATE);
    for (InventorySearchType type : InventorySearchType.values()) {
      for (String ownedBy : Arrays.asList(null, "", user.getUsername())) {
        for (InventorySearchDeletedOption deleted : InventorySearchDeletedOption.values()) {
          for (String orderBy : orderBys) {
            for (SortOrder sortOrder : SortOrder.values()) {
              for (long pageNumber : new long[] {0, 1, 9}) {
                PaginationCriteria<InventoryRecord> pgCrit =
                    PaginationCriteria.createForClass(
                        InventoryRecord.class, orderBy, sortOrder.name(), pageNumber, 5);
                ApiInventorySearchResult expected =
                    searchBasketContentAsBefore(
                        basket.getId(), ownedBy, type, deleted, pgCrit, user);
                ApiInventorySearchResult actual =
                    basketApiMgr.searchForBasketContent(
                        basket.getId(), ownedBy, type, deleted, pgCrit, user);
                String combination =
                    Stream.of(type, ownedBy, deleted, orderBy, sortOrder, pageNumber)
                        .map(String::valueOf)
                        .collect(Collectors.joining(","));
                assertEquals(globalIds(expected), globalIds(actual), combination);
                assertEquals(expected.getTotalHits(), actual.getTotalHits(), combination);
                assertEquals(expected.getPageNumber(), actual.getPageNumber(), combination);
              }
            }
          }
        }
      }
    }
  }

  /* the implementation before RSDEV-1750, kept as the parity oracle */
  private ApiInventorySearchResult searchBasketContentAsBefore(
      Long basketId,
      String ownedBy,
      InventorySearchType searchType,
      InventorySearchDeletedOption deletedOption,
      PaginationCriteria<InventoryRecord> pgCrit,
      User user) {
    List<InventoryRecord> children = new ArrayList<>();
    for (String globalId : basketApiMgr.getBasketById(basketId, user).getContentGlobalIds()) {
      children.add(
          invPermissionUtils.getInvRecByGlobalIdOrThrowNotFoundException(
              new GlobalIdentifier(globalId)));
    }
    Stream<InventoryRecord> filtered = children.stream();
    if (searchType != InventorySearchType.ALL) {
      filtered =
          filtered.filter(
              ir ->
                  ir.getType()
                      .equals(InventoryRecord.InventoryRecordType.valueOf(searchType.name())));
    }
    if (ownedBy != null && !ownedBy.isBlank()) {
      filtered = filtered.filter(ir -> ir.getOwner().getUsername().equals(ownedBy));
    }
    filtered =
        filtered.filter(
            ir ->
                switch (deletedOption) {
                  case DELETED_ONLY -> ir.isDeleted();
                  case EXCLUDE -> !ir.isDeleted();
                  case INCLUDE -> true;
                });
    List<InventoryRecord> records = filtered.collect(Collectors.toCollection(ArrayList::new));
    return sampleApiMgr.sortRepaginateConvertToApiInventorySearchResult(pgCrit, records, user);
  }

  private static List<String> globalIds(ApiInventorySearchResult result) {
    return result.getRecords().stream()
        .map(ApiInventoryRecordInfo::getGlobalId)
        .collect(Collectors.toList());
  }
}
