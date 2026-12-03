package com.researchspace.booking.service;

import static com.researchspace.featureflags.FeatureFlags.BOOKING_ENABLED;

import com.researchspace.booking.dao.BookingConfigurationDao;
import com.researchspace.model.User;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.resourceaccess.ResourceRoleScheme;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** The instruments a caller can book, for Inventory's {@code bookable} search filter. */
@Component
public class BookableInstruments {

  private @Autowired BookingConfigurationDao bookingConfigurationDao;
  private @Autowired BookingResourceRoleScheme bookingRoleScheme;
  private @Autowired FeatureFlagManager featureFlags;

  /**
   * Database IDs of the instruments with an active, enabled Booking configuration the caller can
   * read; none while Booking is off for the caller.
   */
  public Set<Long> idsFor(User caller) {
    if (!featureFlags.isFeatureFlagEnabled(BOOKING_ENABLED, caller)) {
      return Set.of();
    }
    return bookingConfigurationDao.findBookableInstrumentIds(
        caller, bookingRoleScheme.rolesWithCapability(ResourceRoleScheme.READ_RESOURCE_CAPABILITY));
  }
}
