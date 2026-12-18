package com.researchspace.service.inventory.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.dao.BasketDao;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Basket;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.service.inventory.SampleApiManager;
import com.researchspace.testutils.TestFactory;
import jakarta.ws.rs.NotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BasketApiManagerImplTest {

  private static final long BASKET_ID = 5L;

  @Mock private BasketDao basketDao;
  @Mock private InventoryPermissionUtils invPermissions;
  @Mock private MessageSourceUtils messages;
  @Mock private SampleApiManager sampleApiManager;
  @InjectMocks private BasketApiManagerImpl basketApiManager;

  private User owner;

  @BeforeEach
  void setUp() {
    owner = TestFactory.createAnyUser("basketOwner");
  }

  @Test
  void basketContentDoesNotConvertBeforePaging() {
    Basket basket = basketWithSubSamples(30);
    when(basketDao.getSafeNull(BASKET_ID)).thenReturn(Optional.of(basket));
    PaginationCriteria<InventoryRecord> pgCrit =
        PaginationCriteria.createDefaultForClass(InventoryRecord.class);
    ApiInventorySearchResult expected = new ApiInventorySearchResult();
    when(sampleApiManager.sortRepaginateConvertToApiInventorySearchResult(
            eq(pgCrit), anyList(), eq(owner)))
        .thenReturn(expected);

    ApiInventorySearchResult result =
        basketApiManager.searchForBasketContent(
            BASKET_ID,
            null,
            InventorySearchType.ALL,
            InventorySearchDeletedOption.INCLUDE,
            pgCrit,
            owner);

    assertEquals(expected, result);
    verify(sampleApiManager, never())
        .setOtherFieldsForOutgoingApiInventoryRecord(any(), any(), any());
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<InventoryRecord>> records = ArgumentCaptor.forClass(List.class);
    verify(sampleApiManager)
        .sortRepaginateConvertToApiInventorySearchResult(eq(pgCrit), records.capture(), eq(owner));
    assertEquals(basketRecords(basket), records.getValue());
  }

  @Test
  void getBasketContentGlobalIdsReturnsItemOrderWithoutConversion() {
    Basket basket = basketWithSubSamples(3);
    when(basketDao.getSafeNull(BASKET_ID)).thenReturn(Optional.of(basket));

    List<String> globalIds = basketApiManager.getBasketContentGlobalIds(BASKET_ID, owner);

    assertEquals(List.of("SS100", "SS101", "SS102"), globalIds);
    verifyNoInteractions(sampleApiManager, invPermissions);
  }

  @Test
  void getBasketContentGlobalIdsRejectsOtherUsersBasket() {
    Basket basket = basketWithSubSamples(1);
    when(basketDao.getSafeNull(BASKET_ID)).thenReturn(Optional.of(basket));
    User otherUser = TestFactory.createAnyUser("otherUser");

    assertThrows(
        NotFoundException.class,
        () -> basketApiManager.getBasketContentGlobalIds(BASKET_ID, otherUser));
  }

  @Test
  void getBasketContentGlobalIdsOfEmptyBasketIsEmptyNotNull() {
    Basket basket = basketWithSubSamples(0);
    when(basketDao.getSafeNull(BASKET_ID)).thenReturn(Optional.of(basket));

    assertTrue(basketApiManager.getBasketContentGlobalIds(BASKET_ID, owner).isEmpty());
  }

  private Basket basketWithSubSamples(int count) {
    Sample sample = TestFactory.createBasicSampleWithSubSamples(owner, count);
    Basket basket = new Basket();
    basket.setId(BASKET_ID);
    basket.setOwner(owner);
    long id = 100;
    for (SubSample subSample : sample.getSubSamples()) {
      if (basket.getItems().size() == count) {
        break;
      }
      subSample.setId(id++);
      basket.addInventoryItem(subSample);
    }
    return basket;
  }

  private static List<InventoryRecord> basketRecords(Basket basket) {
    List<InventoryRecord> records = new ArrayList<>();
    basket.getItems().forEach(item -> records.add(item.getInventoryRecord()));
    return records;
  }
}
