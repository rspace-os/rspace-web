package com.researchspace.booking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.ResolvedBookableTarget;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.model.inventory.Instrument;
import java.util.Optional;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TimeSlotBookingActiveUserTest {

  private final TimeSlotBookingManagerTest fixture = new TimeSlotBookingManagerTest();
  private User active;

  @BeforeEach
  void setUp() {
    fixture.setUp();
    active = fixture.actor;
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void createRejectsAnInactiveSubjectBeforeLocking(InactiveUserCase inactive) {
    assertRejected(
        inactive, () -> fixture.manager.createBooking(create(), inactive.user(), active));
    verifyNoInteractions(fixture.configurationDao);
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void createRejectsAnInactiveActorOnADelegatedCall(InactiveUserCase inactive) {
    assertRejected(
        inactive, () -> fixture.manager.createBooking(create(), active, inactive.user()));
    verifyNoInteractions(fixture.configurationDao);
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void updateRejectsAnInactiveSubjectOrActorBeforeReading(InactiveUserCase inactive) {
    var patch = new TimeSlotBookingManager.Patch(null, null, true, "Changed", null);
    assertRejected(
        inactive, () -> fixture.manager.updateBooking(41L, patch, inactive.user(), active));
    assertRejected(
        inactive, () -> fixture.manager.updateBooking(41L, patch, active, inactive.user()));
    verifyNoInteractions(fixture.bookingDao);
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void readsRejectAnInactiveCaller(InactiveUserCase inactive) {
    assertRejected(
        inactive,
        () -> fixture.manager.getBookings(ResourceRequest.unpaged(null), inactive.user()));
    assertRejected(inactive, () -> fixture.manager.getBooking(41L, inactive.user()));
    verifyNoInteractions(fixture.bookingDao);
  }

  @Test
  void delegatedCreateSucceedsWithTwoDistinctActiveUsers() {
    User delegate = InactiveUserCase.active(2L);
    BookingConfiguration configuration = TimeSlotBookingManagerTest.configuration(4L, 12L, true);
    when(fixture.configurationDao.lockActiveByTarget(create().target().reference()))
        .thenReturn(Optional.of(configuration));
    when(fixture.bookingDao.findFirstOverlap(any(), any(), any(), any(), any()))
        .thenReturn(Optional.empty());

    TimeSlotBooking created = fixture.manager.createBooking(create(), active, delegate);

    assertSame(active, created.getRequester());
    assertSame(configuration, created.getBookingConfiguration());
  }

  private static TimeSlotBookingManager.Create create() {
    Instrument instrument = new Instrument();
    instrument.setId(12L);
    return new TimeSlotBookingManager.Create(
        new ResolvedBookableTarget(
            new BookableTargetReference(BookableTargetType.INSTRUMENT, 12L), instrument),
        TimeSlotBookingManagerTest.start(),
        TimeSlotBookingManagerTest.end(),
        "Image plate 4");
  }

  static void assertRejected(InactiveUserCase inactive, Runnable call) {
    assertEquals(
        inactive.message, assertThrows(AuthorizationException.class, call::run).getMessage());
  }
}
