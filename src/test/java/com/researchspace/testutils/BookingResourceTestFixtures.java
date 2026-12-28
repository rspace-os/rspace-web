package com.researchspace.testutils;

import static com.researchspace.featureflags.FeatureFlags.BOOKING_ENABLED;

import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v2.resource.ApiV2ResourceException;
import com.researchspace.api.v2.resource.ApiV2ResourceSpec;
import com.researchspace.api.v2.resource.ResourceOperation;
import com.researchspace.booking.dao.TimeSlotBookingDao;
import com.researchspace.booking.service.BookingConfigurationManager;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.featureflags.FeatureFlagResource;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingState;
import com.researchspace.model.booking.ResolvedBookableTarget;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.collection.ResolvedResourceReference;
import com.researchspace.model.collection.ResourceReference;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.FeatureFlagManager.Patch;
import com.researchspace.service.UserManager;
import com.researchspace.service.impl.AbstractAppInitializor;
import java.time.Instant;
import java.util.Date;
import java.util.function.Supplier;
import org.hibernate.Hibernate;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

public final class BookingResourceTestFixtures {

  private BookingResourceTestFixtures() {}

  /** Sets the active transaction's MariaDB snapshot mode and restores it before pool return. */
  public static void useSnapshotIsolation(JdbcTemplate jdbc, boolean enabled) {
    Integer original =
        jdbc.queryForObject("SELECT @@session.innodb_snapshot_isolation", Integer.class);
    jdbc.execute("SET SESSION innodb_snapshot_isolation = " + (enabled ? 1 : 0));
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            jdbc.execute("SET SESSION innodb_snapshot_isolation = " + original);
          }
        });
  }

  public static ApiV2ResourceException translate(
      ApiV2ResourceSpec<?, ?> spec, ResourceOperation operation, RuntimeException failure) {
    return spec.errorMappings().get(operation).stream()
        .filter(mapping -> mapping.exceptionType() == failure.getClass())
        .findFirst()
        .orElseThrow()
        .translate(failure);
  }

  public static ResolvedResourceReference<BookableTargetType, Long> resolved(long id) {
    Instrument instrument = new Instrument();
    instrument.setId(id);
    return new ResolvedResourceReference<>(
        new ResourceReference<>(BookableTargetType.INSTRUMENT, id), instrument);
  }

  public static TimeSlotBooking booking(
      User requester, Date start, Date end, Date createdAt, Date updatedAt) {
    BookingConfiguration configuration = new BookingConfiguration();
    configuration.setTimeZone("Europe/Berlin");
    configuration.replaceTarget(new BookableTargetReference(BookableTargetType.INSTRUMENT, 12L));
    TimeSlotBooking booking = new TimeSlotBooking();
    booking.setId(41L);
    booking.setBookingConfiguration(configuration);
    booking.setRequester(requester);
    booking.setStartTime(start);
    booking.setEndTime(end);
    booking.setState(BookingState.CONFIRMED);
    booking.setPurpose("Secret");
    if (createdAt != null) {
      booking.setCreatedAt(createdAt);
    }
    if (updatedAt != null) {
      booking.setUpdatedAt(updatedAt);
    }
    return booking;
  }

  /** A test body that may throw checked exceptions. */
  @FunctionalInterface
  public interface CheckedTestAction {
    void run() throws Exception;
  }

  /**
   * Turns Booking on through its feature-flag baseline and returns the action that restores the
   * previous baseline, or a no-op when Booking was already on.
   */
  public static Runnable enableBookings(ApplicationContext context) {
    FeatureFlagManager flags = context.getBean(FeatureFlagManager.class);
    User sysadmin =
        context.getBean(UserManager.class).getUserByUsername(AbstractAppInitializor.SYSADMIN_UNAME);
    Supplier<IllegalStateException> missingBookingFlag =
        () -> new IllegalStateException("bookingEnabled feature flag is not registered");
    FeatureFlagResource original =
        flags.getFeatureFlag(BOOKING_ENABLED, sysadmin).orElseThrow(missingBookingFlag);
    if (original.isValue()) {
      return () -> {};
    }
    boolean previousBaseline = original.isBaselineValue();
    flags
        .updateFeatureFlag(BOOKING_ENABLED, new Patch(true, false, null), sysadmin, sysadmin)
        .orElseThrow(missingBookingFlag);
    return () ->
        flags.updateFeatureFlag(
            BOOKING_ENABLED, new Patch(previousBaseline, false, null), sysadmin, sysadmin);
  }

  /** Enables Booking for {@code fixture} and restores the previous baseline during cleanup. */
  public static void enableBookings(ApiV2Fixture fixture) {
    fixture.addCleanUp(enableBookings(fixture.context()));
  }

  /** Runs {@code action} with Booking enabled, then restores the previous baseline. */
  public static void withBookingEnabled(ApplicationContext context, CheckedTestAction action)
      throws Exception {
    Runnable restore = enableBookings(context);
    try {
      action.run();
    } finally {
      restore.run();
    }
  }

  /** Creates one booking configuration targeting {@code instrumentId} and returns its ID. */
  public static long configureBooking(ApiV2Fixture fixture, long instrumentId, String timezone) {
    return configureBooking(fixture, instrumentId, timezone, fixture.sysadminKey());
  }

  /** Creates one booking configuration as the caller identified by {@code apiKey}. */
  public static long configureBooking(
      ApiV2Fixture fixture, long instrumentId, String timezone, String apiKey) {
    enableBookings(fixture);
    String body =
        """
        {"enabled":true,"target":{"relationTo":"instruments","value":%d}}\
        """
            .formatted(instrumentId);
    return fixture.createdId("/api/v2/booking-configurations", body, apiKey);
  }

  /** Creates one confirmed booking through the public endpoint. */
  public static long bookInstrument(
      ApiV2Fixture fixture, long instrumentId, Instant start, Instant end) {
    return bookInstrument(fixture, instrumentId, start, end, fixture.userKey());
  }

  /** Creates one confirmed booking as the caller identified by {@code apiKey}. */
  public static long bookInstrument(
      ApiV2Fixture fixture, long instrumentId, Instant start, Instant end, String apiKey) {
    enableBookings(fixture);
    String body =
        """
        {"target":{"relationTo":"instruments","value":%d},"start":"%s","end":"%s"}\
        """
            .formatted(instrumentId, start, end);
    long id = fixture.createdId("/api/v2/bookings", body, apiKey);
    TimeSlotBookingDao bookings = fixture.context().getBean(TimeSlotBookingDao.class);
    fixture.addCleanUp(
        () ->
            new TransactionTemplate(fixture.context().getBean(PlatformTransactionManager.class))
                .executeWithoutResult(ignored -> bookings.remove(id)));
    return id;
  }

  /**
   * Creates an enabled UTC booking configuration for {@code apiInstrument}, owned by {@code owner}.
   */
  public static BookingConfiguration bookingConfigurationFor(
      ApplicationContext context, ApiInstrument apiInstrument, User owner) {
    Instrument instrument =
        new TransactionTemplate(context.getBean(PlatformTransactionManager.class))
            .execute(
                ignored -> {
                  Instrument loaded =
                      context.getBean(InstrumentDao.class).get(apiInstrument.getId());
                  Hibernate.initialize(loaded.getOwner());
                  return loaded;
                });
    BookableTargetReference target =
        new BookableTargetReference(BookableTargetType.INSTRUMENT, apiInstrument.getId());
    return context
        .getBean(BookingConfigurationManager.class)
        .createConfiguration(
            new BookingConfigurationManager.Create(
                true, "UTC", new ResolvedBookableTarget(target, instrument)),
            owner,
            owner);
  }
}
