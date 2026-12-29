package com.researchspace.integrations.clustermarket.service;

import com.researchspace.integrations.clustermarket.model.ClustermarketBooking;
import com.researchspace.integrations.clustermarket.model.ClustermarketEquipment;
import com.researchspace.integrations.clustermarket.repository.ClustermarketBookingRepository;
import com.researchspace.integrations.clustermarket.repository.ClustermarketEquipmentRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** Transactions come from the {@code managerTx} advisor in applicationContext-service.xml. */
@Service
public class ClustermarketCacheManagerImpl implements ClustermarketCacheManager {
  private final ClustermarketBookingRepository bookingRepository;
  private final ClustermarketEquipmentRepository equipmentRepository;

  public ClustermarketCacheManagerImpl(
      ClustermarketBookingRepository bookingRepository,
      ClustermarketEquipmentRepository equipmentRepository) {
    this.bookingRepository = bookingRepository;
    this.equipmentRepository = equipmentRepository;
  }

  @Override
  public List<ClustermarketBooking> findBookings(List<Long> ids) {
    return bookingRepository.findByIds(ids);
  }

  @Override
  public void saveBookings(List<ClustermarketBooking> bookings) {
    bookings.forEach(bookingRepository::save);
  }

  @Override
  public List<ClustermarketEquipment> findEquipment(List<Long> ids) {
    return equipmentRepository.findByIds(ids);
  }

  @Override
  public void saveEquipment(List<ClustermarketEquipment> equipment) {
    equipment.forEach(equipmentRepository::save);
  }
}
