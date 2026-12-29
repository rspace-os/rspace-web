package com.researchspace.service.inventory;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.researchspace.api.v1.model.ApiBasket;
import com.researchspace.api.v1.model.ApiBasketInfo;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.InventoryRecord;
import java.util.List;

/**
 * Inventory baskets: each user's own lists of inventory items.
 *
 * <p>Methods that take a basket id act only on a basket owned by {@code user}. A basket that does
 * not exist, or belongs to anyone else (sysadmins included), throws {@link
 * jakarta.ws.rs.NotFoundException}.
 */
public interface BasketApiManager {

  List<ApiBasketInfo> getBasketsForUser(User user);

  ApiBasket getBasketById(Long basketId, User user);

  ApiBasket createNewBasket(String name, List<String> globalIds, User user);

  ApiBasket updateApiBasket(ApiBasket basketUpdate, User user);

  ApiBasket addItemsToBasket(Long basketId, List<String> itemGlobalIds, User user);

  ApiBasket removeItemsFromBasket(Long basketId, List<String> itemGlobalIds, User user);

  void deleteBasketById(Long basketId, User user);

  /**
   * Global ids of the records in the basket, without converting the records to API objects.
   *
   * @return global ids in basket order; an empty list for an empty basket, never null
   * @throws jakarta.ws.rs.NotFoundException if the basket does not exist or is not owned by {@code
   *     user}
   */
  List<String> getBasketContentGlobalIds(Long basketId, User user);

  ApiInventorySearchResult searchForBasketContent(
      Long basketId,
      String ownedBy,
      InventorySearchType searchType,
      InventorySearchDeletedOption deletedItemsOption,
      PaginationCriteria<InventoryRecord> pgCrit,
      User user);
}
