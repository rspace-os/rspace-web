package com.researchspace.booking.service;

import static com.researchspace.featureflags.FeatureFlags.BOOKING_ENABLED;

import com.researchspace.model.User;
import com.researchspace.model.booking.BookingSubjects;
import com.researchspace.service.FeatureFlagManager;
import java.util.Objects;
import java.util.function.Supplier;
import org.apache.shiro.authz.AuthorizationException;

/** Precondition checks shared by Booking operations. Each caller supplies its own failure. */
public final class BookingAccessGuards {

  private static final String FORBIDDEN = "errors.api.v2.forbidden";

  private BookingAccessGuards() {}

  /** Throws the supplied exception unless Booking is enabled for the subject. */
  public static void requireEnabled(
      FeatureFlagManager flags, User subject, Supplier<? extends RuntimeException> disabled) {
    if (!flags.isFeatureFlagEnabled(BOOKING_ENABLED, subject)) {
      throw disabled.get();
    }
  }

  /**
   * Requires an active user: a missing one is unauthenticated, a disabled or locked one is
   * forbidden.
   */
  public static void requireActive(User user) {
    if (user == null) {
      throw new AuthorizationException("errors.api.v2.authenticationRequired");
    }
    if (!BookingSubjects.isActive(user)) {
      throw new AuthorizationException(FORBIDDEN);
    }
  }

  /** Requires both the subject and the actor of a possibly delegated call to be active. */
  public static void requireActive(User subject, User actor) {
    requireActive(subject);
    requireActive(actor);
  }

  /** Throws 403 unless the user is a sysadmin. */
  public static void requireSysadmin(User user) {
    if (user == null || !user.hasSysadminRole()) {
      throw new AuthorizationException(FORBIDDEN);
    }
  }

  /** Throws 403 unless both users are present and the actor acts as themself. */
  public static void requireDirectCaller(User subject, User actor) {
    if (subject == null || actor == null || !Objects.equals(subject.getId(), actor.getId())) {
      throw new AuthorizationException(FORBIDDEN);
    }
  }
}
