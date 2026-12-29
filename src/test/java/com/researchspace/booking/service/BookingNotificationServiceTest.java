package com.researchspace.booking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.dao.InstrumentDao;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingEventKind;
import com.researchspace.model.booking.BookingTimeFormat;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.comms.data.BookingNotificationData;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.CommunicationNotifyPolicy;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.NotificationConfig;
import com.researchspace.service.UserLocaleService;
import com.researchspace.testutils.TestFactory;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.i18n.LocaleContextHolder;

class BookingNotificationServiceTest {

  private static final long BOOKING_ID = 42L;
  private static final long INSTRUMENT_ID = 12L;

  private final InstrumentDao instrumentDao = mock(InstrumentDao.class);
  private final CommunicationManager communicationManager = mock(CommunicationManager.class);
  private final BookingNotificationRecipientReader recipientReader =
      mock(BookingNotificationRecipientReader.class);
  private final BookingNotificationMessageFormatter messageFormatter =
      new BookingNotificationMessageFormatter(
          new JsonMessageSource(), "https://rspace.example.org/");
  private final BookingNotificationService service =
      new BookingNotificationService(
          instrumentDao,
          communicationManager,
          recipientReader,
          messageFormatter,
          new UserLocaleService());

  @BeforeEach
  void setUp() {
    LocaleContextHolder.setLocale(Locale.US);
  }

  @AfterEach
  void resetLocale() {
    LocaleContextHolder.resetLocaleContext();
  }

  @ParameterizedTest
  @EnumSource(
      value = NotificationType.class,
      names = {
        "NOTIFICATION_BOOKING_CREATED",
        "NOTIFICATION_BOOKING_CANCELLED",
        "NOTIFICATION_BOOKING_CHANGED"
      })
  void notifiesSelectedSubscriberWithRenderedMessageAndConfig(NotificationType notificationType) {
    User actor = user(1L, "actor");
    User recipient = user(2L, "recipient");
    Instrument instrument = instrument("<Mic & scope>");
    TimeSlotBooking booking = booking(BOOKING_ID, BookingEventKind.BOOKING, actor);
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));
    List<BookingNotificationRecipient> recipients =
        List.of(
            new BookingNotificationRecipient(
                recipient, ZoneId.of("Europe/Berlin"), BookingTimeFormat.AUTOMATIC, false));
    when(recipientReader.selectRecipients(
            INSTRUMENT_ID, notificationType, actor.getId(), actor.getId()))
        .thenReturn(recipients);

    // Time changes always carry the interval before the edit.
    if (notificationType == NotificationType.NOTIFICATION_BOOKING_CHANGED) {
      service.notifyChanged(
          booking,
          actor,
          Instant.parse("2026-01-02T01:04:05Z"),
          Instant.parse("2026-01-02T02:04:05Z"));
    } else {
      service.notify(booking, actor, notificationType);
    }

    ArgumentCaptor<NotificationConfig> config = ArgumentCaptor.forClass(NotificationConfig.class);
    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(communicationManager).notify(eq(actor), isNull(), config.capture(), message.capture());

    assertEquals(notificationType, config.getValue().getNotificationType());
    assertEquals(true, config.getValue().isBroadcast());
    assertEquals(CommunicationNotifyPolicy.ALWAYS_NOTIFY, config.getValue().getPolicyOverride());
    assertEquals(false, config.getValue().isRecordAuthorisationRequired());
    assertEquals(Set.of(recipient), config.getValue().getNotificationTargetsOverride());
    assertTrue(config.getValue().isIncludeOriginator());
    // CommunicationManager mutates this set before persisting recipients.
    config.getValue().getNotificationTargetsOverride().remove(actor);
    BookingNotificationData data =
        (BookingNotificationData) config.getValue().getNotificationData();
    assertEquals("42", data.getBookingId());
    assertEquals("<Mic & scope>", data.getInstrumentName());
    assertEquals("IN12", data.getInstrumentGlobalIdentifier());
    assertEquals("Europe/Berlin", data.getEmailDisplayTimezone());
    assertEquals(BookingTimeFormat.AUTOMATIC, data.getEmailTimeFormat());
    assertEquals("2026-01-02T03:04:05Z", data.getStartTime());
    assertEquals("2026-01-02T04:04:05Z", data.getEndTime());
    assertFalse(config.getValue().isNotificationEventPreferenceOverride());
    // The saved message is also the email body, so it links with absolute URLs.
    String bookingLink =
        "<a href=\"https://rspace.example.org/booking/calendar/bookings/42\">42</a>";
    String itemLink =
        "<a href=\"https://rspace.example.org/booking/bookable-items/IN12\">"
            + "&lt;Mic &amp; scope&gt; (IN12)</a>";
    String expectedMessage =
        notificationType == NotificationType.NOTIFICATION_BOOKING_CREATED
            ? "Booking "
                + bookingLink
                + " was created for instrument "
                + itemLink
                + " from Jan 2, 2026, 4:04 AM CET (Europe/Berlin) to "
                + "5:04 AM CET (Europe/Berlin)."
            : "Booking "
                + bookingLink
                + " for instrument "
                + itemLink
                + " was cancelled. It was "
                + "scheduled from Jan 2, 2026, 4:04 AM CET (Europe/Berlin) to "
                + "5:04 AM CET (Europe/Berlin).";
    if (notificationType == NotificationType.NOTIFICATION_BOOKING_CHANGED) {
      expectedMessage =
          "Booking "
              + bookingLink
              + " for instrument "
              + itemLink
              + " was changed from Jan 2, 2026, 2:04 AM CET (Europe/Berlin)–3:04 AM CET"
              + " (Europe/Berlin) to Jan 2, 2026, 4:04 AM CET (Europe/Berlin)–5:04 AM CET"
              + " (Europe/Berlin).";
    }
    assertEquals(expectedMessage, message.getValue().replace('\u202f', ' '));
  }

  @Test
  void writesEachBodyInItsRecipientsLocaleRatherThanTheActorsRequestLocale() {
    User actor = user(1L, "actor");
    User recipient = user(2L, "recipient");
    UserLocaleService locales = mock(UserLocaleService.class);
    when(locales.getLocaleFor(recipient)).thenReturn(Locale.GERMANY);
    TimeSlotBooking booking = booking(BOOKING_ID, BookingEventKind.BOOKING, actor);
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument("Scope")));
    when(recipientReader.selectRecipients(
            INSTRUMENT_ID,
            NotificationType.NOTIFICATION_BOOKING_CREATED,
            actor.getId(),
            actor.getId()))
        .thenReturn(
            List.of(
                new BookingNotificationRecipient(
                    recipient, ZoneId.of("Europe/Berlin"), BookingTimeFormat.AUTOMATIC, false)));

    new BookingNotificationService(
            instrumentDao, communicationManager, recipientReader, messageFormatter, locales)
        .notify(booking, actor, NotificationType.NOTIFICATION_BOOKING_CREATED);

    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(communicationManager).notify(eq(actor), isNull(), any(), message.capture());
    assertTrue(message.getValue().contains("02.01.2026"), message.getValue());
    assertTrue(message.getValue().contains("MEZ (Europe/Berlin)"), message.getValue());
  }

  @ParameterizedTest
  @EnumSource(
      value = NotificationType.class,
      names = {
        "NOTIFICATION_BOOKING_CREATED",
        "NOTIFICATION_BOOKING_CANCELLED",
        "NOTIFICATION_BOOKING_CHANGED"
      })
  void deliversSelfTargetedNotificationToCommunicationManager(NotificationType notificationType) {
    User actor = user(1L, "actor");
    User recipient = actor;
    Instrument instrument = instrument("<Mic & scope>");
    TimeSlotBooking booking = booking(BOOKING_ID, BookingEventKind.BOOKING, actor);
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));
    when(recipientReader.selectRecipients(
            INSTRUMENT_ID, notificationType, actor.getId(), actor.getId()))
        .thenReturn(
            List.of(
                new BookingNotificationRecipient(
                    recipient, ZoneId.of("Europe/Berlin"), BookingTimeFormat.H12, false)));

    service.notify(booking, actor, notificationType);

    ArgumentCaptor<NotificationConfig> config = ArgumentCaptor.forClass(NotificationConfig.class);
    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(communicationManager).notify(eq(actor), isNull(), config.capture(), message.capture());

    assertEquals(notificationType, config.getValue().getNotificationType());
    assertEquals(true, config.getValue().isBroadcast());
    assertEquals(CommunicationNotifyPolicy.ALWAYS_NOTIFY, config.getValue().getPolicyOverride());
    assertEquals(false, config.getValue().isRecordAuthorisationRequired());
    assertFalse(config.getValue().isNotificationEventPreferenceOverride());
    assertEquals(Set.of(recipient), config.getValue().getNotificationTargetsOverride());
    assertTrue(config.getValue().isIncludeOriginator());
  }

  @Test
  void sendsSeparateMessagesUsingEachSelectedRecipientsZoneAndClock() {
    User actor = user(1L, "actor");
    User berlinRecipient = user(2L, "berlinRecipient");
    User losAngelesRecipient = user(3L, "losAngelesRecipient");
    when(instrumentDao.getSafeNull(INSTRUMENT_ID))
        .thenReturn(Optional.of(instrument("Microscope")));
    when(recipientReader.selectRecipients(
            INSTRUMENT_ID,
            NotificationType.NOTIFICATION_BOOKING_CREATED,
            actor.getId(),
            actor.getId()))
        .thenReturn(
            List.of(
                new BookingNotificationRecipient(
                    berlinRecipient,
                    ZoneId.of("Europe/Berlin"),
                    BookingTimeFormat.AUTOMATIC,
                    false),
                new BookingNotificationRecipient(
                    losAngelesRecipient,
                    ZoneId.of("America/Los_Angeles"),
                    BookingTimeFormat.H24,
                    false)));

    service.notify(
        booking(BOOKING_ID, BookingEventKind.BOOKING, actor),
        actor,
        NotificationType.NOTIFICATION_BOOKING_CREATED);

    ArgumentCaptor<NotificationConfig> configs = ArgumentCaptor.forClass(NotificationConfig.class);
    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    verify(communicationManager, times(2))
        .notify(eq(actor), isNull(), configs.capture(), messages.capture());
    assertEquals(
        Set.of(berlinRecipient), configs.getAllValues().get(0).getNotificationTargetsOverride());
    assertEquals(
        Set.of(losAngelesRecipient),
        configs.getAllValues().get(1).getNotificationTargetsOverride());
    assertEquals(
        List.of("Europe/Berlin", "America/Los_Angeles"),
        configs.getAllValues().stream()
            .map(
                config ->
                    ((BookingNotificationData) config.getNotificationData())
                        .getEmailDisplayTimezone())
            .toList());
    assertEquals(
        List.of(BookingTimeFormat.AUTOMATIC, BookingTimeFormat.H24),
        configs.getAllValues().stream()
            .map(
                config ->
                    ((BookingNotificationData) config.getNotificationData()).getEmailTimeFormat())
            .toList());
    assertTrue(
        messages.getAllValues().get(0).replace('\u202f', ' ').contains("Jan 2, 2026, 4:04 AM"));
    assertTrue(messages.getAllValues().get(0).contains("CET (Europe/Berlin)"));
    assertTrue(
        messages.getAllValues().get(1).contains("Jan 1, 2026, 19:04"),
        messages.getAllValues().get(1));
    assertTrue(messages.getAllValues().get(1).contains("PST (America/Los_Angeles)"));
  }

  @Test
  void addsCancellationReasonAndPreferenceOverrideForARequesterCancelledBySomeoneElse() {
    User actor = user(1L, "owner");
    User requester = user(2L, "requester");
    Instrument instrument = instrument("Microscope");
    TimeSlotBooking booking = booking(BOOKING_ID, BookingEventKind.BOOKING, requester);
    booking.setCancellationReason("Needs <repair>");
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));
    when(recipientReader.selectRecipients(
            INSTRUMENT_ID,
            NotificationType.NOTIFICATION_BOOKING_CANCELLED,
            actor.getId(),
            requester.getId()))
        .thenReturn(
            List.of(
                new BookingNotificationRecipient(
                    requester, ZoneId.of("Europe/Berlin"), BookingTimeFormat.AUTOMATIC, true)));

    service.notify(booking, actor, NotificationType.NOTIFICATION_BOOKING_CANCELLED);

    ArgumentCaptor<NotificationConfig> config = ArgumentCaptor.forClass(NotificationConfig.class);
    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(communicationManager).notify(eq(actor), isNull(), config.capture(), message.capture());
    assertTrue(config.getValue().isNotificationEventPreferenceOverride());
    assertEquals(Set.of(requester), config.getValue().getNotificationTargetsOverride());
    assertEquals(
        "Needs <repair>",
        ((BookingNotificationData) config.getValue().getNotificationData())
            .getCancellationReason());
    assertTrue(message.getValue().contains("Reason: Needs &lt;repair&gt;"), message.getValue());
  }

  @Test
  void doesNotCreateNotificationsWhenTheSnapshotHasNoEligibleRecipients() {
    User actor = user(1L, "actor");
    when(instrumentDao.getSafeNull(INSTRUMENT_ID))
        .thenReturn(Optional.of(instrument("Microscope")));
    when(recipientReader.selectRecipients(
            INSTRUMENT_ID,
            NotificationType.NOTIFICATION_BOOKING_CREATED,
            actor.getId(),
            actor.getId()))
        .thenReturn(List.of());

    service.notify(
        booking(BOOKING_ID, BookingEventKind.BOOKING, actor),
        actor,
        NotificationType.NOTIFICATION_BOOKING_CREATED);

    verify(communicationManager, never()).notify(any(), any(), any(), any());
  }

  @Test
  void skipsMaintenanceBookingsAndMissingOrDeletedInstruments() {
    User actor = user(1L, "actor");
    Instrument instrument = instrument("Microscope");
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));

    service.notify(
        booking(BOOKING_ID, BookingEventKind.MAINTENANCE, actor),
        actor,
        NotificationType.NOTIFICATION_BOOKING_CREATED);
    verify(instrumentDao, never()).getSafeNull(INSTRUMENT_ID);

    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.empty());
    service.notify(
        booking(BOOKING_ID, BookingEventKind.BOOKING, actor),
        actor,
        NotificationType.NOTIFICATION_BOOKING_CREATED);

    instrument.setRecordDeleted(true);
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));
    service.notify(
        booking(BOOKING_ID, BookingEventKind.BOOKING, actor),
        actor,
        NotificationType.NOTIFICATION_BOOKING_CREATED);

    verify(recipientReader, never()).selectRecipients(any(), any(), any(), any());
    verify(communicationManager, never()).notify(any(), any(), any(), any());
  }

  @Test
  void restoresHaveTheirOwnTypeAndLabel() {
    User actor = user(1L, "actor");
    when(instrumentDao.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument("Scope")));
    when(recipientReader.selectRecipients(eq(INSTRUMENT_ID), any(), eq(1L), eq(1L)))
        .thenReturn(
            List.of(
                new BookingNotificationRecipient(
                    actor, ZoneId.of("UTC"), BookingTimeFormat.H24, false)));
    service.notifyRestored(booking(BOOKING_ID, BookingEventKind.BOOKING, actor), actor);
    ArgumentCaptor<NotificationConfig> config = ArgumentCaptor.forClass(NotificationConfig.class);
    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(communicationManager).notify(eq(actor), isNull(), config.capture(), message.capture());
    assertEquals("NOTIFICATION_BOOKING_RESTORED", config.getValue().getNotificationType().name());
    assertTrue(message.getValue().contains("was restored"));
    assertTrue(actor.wantsNotificationFor(config.getValue().getNotificationType()));
    actor.setPreference(
        new UserPreference(Preference.NOTIFICATION_BOOKING_CREATED_PREF, actor, "false"));
    assertFalse(actor.wantsNotificationFor(config.getValue().getNotificationType()));
  }

  private static User user(long id, String username) {
    User user = TestFactory.createAnyUser(username);
    user.setId(id);
    return user;
  }

  private static Instrument instrument(String name) {
    Instrument instrument = new Instrument();
    instrument.setId(INSTRUMENT_ID);
    instrument.setName(name);
    return instrument;
  }

  private static TimeSlotBooking booking(long id, BookingEventKind kind, User requester) {
    BookingConfiguration configuration = new BookingConfiguration();
    configuration.replaceTarget(
        new BookableTargetReference(BookableTargetType.INSTRUMENT, INSTRUMENT_ID));
    TimeSlotBooking booking = new TimeSlotBooking();
    booking.setId(id);
    booking.setBookingConfiguration(configuration);
    booking.setRequester(requester);
    booking.setKind(kind);
    booking.setStartTime(Date.from(Instant.parse("2026-01-02T03:04:05Z")));
    booking.setEndTime(Date.from(Instant.parse("2026-01-02T04:04:05Z")));
    return booking;
  }
}
