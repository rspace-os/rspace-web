package com.researchspace.integrations.clustermarket.service;

import com.researchspace.integrations.clustermarket.model.ClustermarketBooking;
import com.researchspace.integrations.clustermarket.model.ClustermarketEquipment;
import java.util.List;

/**
 * Database cache of Clustermarket bookings and equipment. Each call runs in its own short
 * transaction, so no connection is held while Clustermarket is called.
 */
public interface ClustermarketCacheManager {

  /**
   * @param ids booking ids, not empty
   * @return the cached bookings among {@code ids}, in no particular order
   */
  List<ClustermarketBooking> findBookings(List<Long> ids);

  /**
   * Saves all {@code bookings} in one transaction: either every row is written or none is. Callers
   * pass rows sorted by id so that overlapping batches insert in the same order.
   */
  void saveBookings(List<ClustermarketBooking> bookings);

  /**
   * @param ids equipment ids, not empty
   * @return the cached equipment among {@code ids}, in no particular order
   */
  List<ClustermarketEquipment> findEquipment(List<Long> ids);

  /**
   * Saves all {@code equipment} in one transaction: either every row is written or none is. Callers
   * pass rows sorted by id so that overlapping batches insert in the same order.
   */
  void saveEquipment(List<ClustermarketEquipment> equipment);
}
