package com.researchspace.booking.service;

import static com.researchspace.booking.service.BookingConfigurationManagerTestFixtures.target;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.booking.service.BookingConfigurationManager.Create;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingEventKind;
import com.researchspace.service.resourceaccess.ResolvedResourceAccess;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A mutation on a target the subject cannot read fails exactly as one on a missing target. */
class BookingTargetConcealmentTest {

  private static final long HIDDEN_TARGET = 13L;
  private static final ResolvedResourceAccess READER =
      new ResolvedResourceAccess(
          Optional.of(BookingResourceRoleScheme.VIEWER),
          Set.of(BookingResourceRoleScheme.READ_RESOURCE),
          List.of());

  enum Hidden {
    MISSING,
    UNREADABLE
  }

  @Test
  void configurationCreateFailsAlikeForMissingAndUnreadableTargets() {
    assertSameFailure(
        InvalidBookableTargetException.class,
        createConfigurations(Hidden.MISSING, "UTC", false),
        createConfigurations(Hidden.UNREADABLE, "UTC", false));
  }

  @Test
  void configurationCreateChecksTheTargetBeforeTheZone() {
    assertSameFailure(
        InvalidBookableTargetException.class,
        createConfigurations(Hidden.MISSING, "Not/AZone", false),
        createConfigurations(Hidden.UNREADABLE, "Not/AZone", false));
  }

  @Test
  void bulkConfigurationCreateHidesALaterTargetBehindAnEarlierForbiddenRow() {
    assertSameFailure(
        InvalidBookableTargetException.class,
        createConfigurations(Hidden.MISSING, "UTC", true),
        createConfigurations(Hidden.UNREADABLE, "UTC", true));
  }

  @Test
  void configurationCreateOnAReadableTargetWithoutEditIsForbidden() {
    var fixture = new BookingConfigurationManagerTestFixtures();
    fixture.setUp();
    when(fixture.itemPermissions.resolveForMutation(
            any(BookingConfiguration.class), eq(fixture.actor)))
        .thenReturn(READER);

    var failure =
        assertThrows(
            AuthorizationException.class,
            () ->
                fixture.manager.createConfiguration(
                    new Create(true, "UTC", target(12L)), fixture.actor, fixture.actor));

    assertEquals("errors.api.v2.forbidden", failure.getMessage());
    fixture.validator.close();
  }

  @Test
  void bookingCreateFailsAlikeForMissingAndUnreadableConfigurations() {
    assertSameFailure(
        BookingTargetUnavailableException.class,
        createBooking(Hidden.MISSING),
        createBooking(Hidden.UNREADABLE));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void bookingCreateOnAReadableConfigurationWithoutTheCapabilityIsForbidden(boolean maintenance) {
    var fixture = new TimeSlotBookingManagerTest();
    fixture.setUp();
    BookingConfiguration configuration = TimeSlotBookingManagerTest.configuration(4L, 12L, true);
    var create = bookingCreate(maintenance);
    when(fixture.configurationDao.lockActiveByTarget(create.target().reference()))
        .thenReturn(Optional.of(configuration));
    when(fixture.accessManager.resolveForMutation(configuration, fixture.actor)).thenReturn(READER);

    var failure =
        assertThrows(
            AuthorizationException.class,
            () -> fixture.manager.createBooking(create, fixture.actor, fixture.actor));

    assertEquals("errors.api.v2.forbidden", failure.getMessage());
    verify(fixture.bookingDao, never()).saveAndFlush(any());
  }

  private static RuntimeException createConfigurations(
      Hidden hidden, String timeZone, boolean earlierForbiddenRow) {
    var fixture = new BookingConfigurationManagerTestFixtures();
    fixture.setUp();
    if (hidden == Hidden.MISSING) {
      when(fixture.instrumentDao.lockById(HIDDEN_TARGET)).thenReturn(Optional.empty());
    } else {
      when(fixture.itemPermissions.resolve(
              argThat(
                  (BookingConfiguration configuration) ->
                      configuration != null
                          && configuration.getTarget().id().equals(HIDDEN_TARGET)),
              eq(fixture.actor)))
          .thenReturn(ResolvedResourceAccess.none());
    }
    List<Create> creates =
        earlierForbiddenRow
            ? List.of(
                new Create(true, timeZone, target(12L)),
                new Create(true, timeZone, target(HIDDEN_TARGET)))
            : List.of(new Create(true, timeZone, target(HIDDEN_TARGET)));
    if (earlierForbiddenRow) {
      when(fixture.itemPermissions.resolveForMutation(
              any(BookingConfiguration.class), eq(fixture.actor)))
          .thenReturn(READER);
    }
    try {
      return assertThrows(
          RuntimeException.class,
          () -> fixture.manager.createConfigurations(creates, fixture.actor, fixture.actor));
    } finally {
      verify(fixture.dao, never()).saveAndFlush(any());
      fixture.validator.close();
    }
  }

  private static RuntimeException createBooking(Hidden hidden) {
    var fixture = new TimeSlotBookingManagerTest();
    fixture.setUp();
    var create = bookingCreate(false);
    if (hidden == Hidden.MISSING) {
      when(fixture.configurationDao.lockActiveByTarget(create.target().reference()))
          .thenReturn(Optional.empty());
    } else {
      BookingConfiguration configuration = TimeSlotBookingManagerTest.configuration(4L, 12L, true);
      when(fixture.configurationDao.lockActiveByTarget(create.target().reference()))
          .thenReturn(Optional.of(configuration));
      when(fixture.accessManager.resolveForMutation(configuration, fixture.actor))
          .thenReturn(ResolvedResourceAccess.none());
    }
    RuntimeException failure =
        assertThrows(
            RuntimeException.class,
            () -> fixture.manager.createBooking(create, fixture.actor, fixture.actor));
    verify(fixture.bookingDao, never()).saveAndFlush(any());
    return failure;
  }

  private static TimeSlotBookingManager.Create bookingCreate(boolean maintenance) {
    return new TimeSlotBookingManager.Create(
        target(12L),
        TimeSlotBookingManagerTest.start(),
        TimeSlotBookingManagerTest.end(),
        null,
        maintenance ? BookingEventKind.MAINTENANCE : BookingEventKind.BOOKING);
  }

  private static void assertSameFailure(
      Class<? extends RuntimeException> expected,
      RuntimeException missing,
      RuntimeException hidden) {
    assertInstanceOf(expected, missing);
    assertEquals(missing.getClass(), hidden.getClass());
    assertEquals(missing.getMessage(), hidden.getMessage());
  }
}
