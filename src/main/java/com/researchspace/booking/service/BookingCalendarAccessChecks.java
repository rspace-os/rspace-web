package com.researchspace.booking.service;

import com.researchspace.booking.service.BookingCalendarManagerImpl.BookingCalendarNotFoundException;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingSubjects;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.resourceaccess.ResolvedResourceAccess;
import org.apache.shiro.authz.AuthorizationException;

/** Shared authorization checks for subscription lifecycles and downloads. */
final class BookingCalendarAccessChecks {

  static boolean hasCapability(
      BookingItemPermissions accessManager,
      BookingConfiguration configuration,
      User subject,
      String capability) {
    ResolvedResourceAccess access = accessManager.resolve(configuration, subject);
    return access.hasCapability(capability);
  }

  static void requireFeatureRead(FeatureFlagManager featureFlags, User subject) {
    requireActiveUser(subject);
    BookingAccessGuards.requireEnabled(
        featureFlags, subject, BookingCalendarNotFoundException::new);
  }

  static void requireActiveUser(User user) {
    if (!BookingSubjects.isActive(user)) {
      throw new AuthorizationException("errors.api.v2.forbidden");
    }
  }
}
