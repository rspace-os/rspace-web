package com.researchspace.testutils;

import static com.researchspace.featureflags.FeatureFlags.BOOKING_ENABLED;

import com.researchspace.model.User;
import com.researchspace.service.FeatureFlagManager;

/**
 * Sets the Booking feature flag's baseline for one test and restores the baseline it found. Fails
 * when the flag is not registered rather than testing against a missing flag.
 */
public final class BookingFlagScope implements AutoCloseable {

  private final FeatureFlagManager flags;
  private final User sysadmin;
  private final boolean originalBaseline;

  private BookingFlagScope(FeatureFlagManager flags, User sysadmin, boolean originalBaseline) {
    this.flags = flags;
    this.sysadmin = sysadmin;
    this.originalBaseline = originalBaseline;
  }

  /** Records the current baseline and turns Booking on. */
  public static BookingFlagScope enable(FeatureFlagManager flags, User sysadmin) {
    BookingFlagScope scope =
        new BookingFlagScope(
            flags,
            sysadmin,
            flags
                .getFeatureFlag(BOOKING_ENABLED, sysadmin)
                .orElseThrow(BookingFlagScope::missing)
                .isBaselineValue());
    scope.set(true);
    return scope;
  }

  /** Sets the baseline for the rest of the test. */
  public void set(boolean enabled) {
    flags
        .updateFeatureFlag(
            BOOKING_ENABLED, new FeatureFlagManager.Patch(enabled, false, null), sysadmin, sysadmin)
        .orElseThrow(BookingFlagScope::missing);
  }

  /** Restores the baseline found by {@link #enable}. */
  @Override
  public void close() {
    set(originalBaseline);
  }

  private static IllegalStateException missing() {
    return new IllegalStateException("bookingEnabled feature flag is not registered");
  }
}
