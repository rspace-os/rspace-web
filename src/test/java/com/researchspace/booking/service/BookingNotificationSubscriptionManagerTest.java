package com.researchspace.booking.service;

import static com.researchspace.booking.service.TimeSlotBookingActiveUserTest.assertRejected;
import static com.researchspace.featureflags.FeatureFlags.BOOKING_ENABLED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.booking.dao.BookingCalendarPermissionGateDao;
import com.researchspace.booking.dao.BookingConfigurationDao;
import com.researchspace.booking.dao.BookingNotificationSubscriptionDao;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.booking.BookableItemNotificationSubscription;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import jakarta.ws.rs.NotFoundException;
import java.sql.SQLException;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class BookingNotificationSubscriptionManagerTest {

  private static final long CONFIGURATION_ID = 70L;
  private static final long INSTRUMENT_ID = 80L;

  private final BookingNotificationSubscriptionDao subscriptions =
      mock(BookingNotificationSubscriptionDao.class);
  private final BookingConfigurationDao configurations = mock(BookingConfigurationDao.class);
  private final InstrumentDao instruments = mock(InstrumentDao.class);
  private final BookingItemPermissions itemPermissions = mock(BookingItemPermissions.class);
  private final UserManager userManager = mock(UserManager.class);
  private final FeatureFlagManager featureFlags = mock(FeatureFlagManager.class);
  private final BookingFreshSubscriptionAccessReader freshAccess =
      mock(BookingFreshSubscriptionAccessReader.class);

  private final BookingCalendarPermissionGateDao permissionGate =
      mock(BookingCalendarPermissionGateDao.class);

  private final User owner = TestFactory.createAnyUser("notify-owner");
  private final User actor = owner;
  private final Instrument instrument = new Instrument();
  private final BookingConfiguration configuration = new BookingConfiguration();
  private final BookingNotificationSubscriptionManager manager =
      new BookingNotificationSubscriptionManagerImpl(
          subscriptions,
          configurations,
          instruments,
          itemPermissions,
          userManager,
          featureFlags,
          freshAccess,
          permissionGate);

  @BeforeEach
  void setUp() {
    when(freshAccess.canReadAll(any(), any())).thenReturn(true);
    owner.setId(5L);
    instrument.setId(INSTRUMENT_ID);
    instrument.setOwner(owner);
    configuration.setId(CONFIGURATION_ID);
    configuration.replaceTarget(
        new BookableTargetReference(BookableTargetType.INSTRUMENT, INSTRUMENT_ID));
    when(featureFlags.isFeatureFlagEnabled(BOOKING_ENABLED, owner)).thenReturn(true);
    when(configurations.getSafeNull(CONFIGURATION_ID)).thenReturn(Optional.of(configuration));
    when(instruments.getSafeNull(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));
    when(instruments.lockById(INSTRUMENT_ID)).thenReturn(Optional.of(instrument));
    when(itemPermissions.resolveAll(any(), eq(owner)))
        .thenReturn(Map.of(CONFIGURATION_ID, BookingAccessTestFixtures.readableAccess()));
  }

  @Test
  void snapshotRejectionKeepsTheNotificationSubscriptionConflictContract() {
    when(subscriptions.findByUserAndInstrumentForUpdate(owner.getId(), INSTRUMENT_ID))
        .thenThrow(new GenericJDBCException("changed", new SQLException("changed", "HY000", 1020)));
    assertThrows(
        BookingNotificationSubscriptionConflictException.class,
        () -> manager.replace(CONFIGURATION_ID, true, "\"v0-000\"", owner, actor));
    verify(subscriptions, never()).saveAndFlush(any());
  }

  @Test
  void preferencesDefaultOwnActionsOnAndPersistBothChoices() {
    when(userManager.getPreferenceForUser(owner, Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS))
        .thenReturn(owner.getValueForPreference(Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS));
    when(userManager.getPreferenceForUser(owner, Preference.BOOKING_NOTIFY_OWN_ACTIONS))
        .thenReturn(owner.getValueForPreference(Preference.BOOKING_NOTIFY_OWN_ACTIONS));
    stubPreference(Preference.NOTIFICATION_BOOKING_CREATED_PREF, true);
    stubPreference(Preference.NOTIFICATION_BOOKING_CANCELLED_PREF, true);
    stubPreference(Preference.BROADCAST_NOTIFICATIONS_BY_EMAIL, false);
    assertTrue(manager.getPreferences(owner, actor).notifyOwnActions());
    assertFalse(
        manager
            .replacePreferences(
                new BookingNotificationSubscriptionManager.PreferenceChanges(
                    true, false, true, true),
                owner,
                actor)
            .notifyOwnActions());
    verify(userManager)
        .setPreference(Preference.BOOKING_NOTIFY_OWN_ACTIONS, "false", owner.getUsername());
    verify(userManager)
        .setPreference(
            Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS, "true", owner.getUsername());
  }

  @Test
  void initializationSnapshotsDefaultOffButNeverOverwritesAnExplicitOptOut() {
    when(userManager.getPreferenceForUser(owner, Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS))
        .thenReturn(
            new UserPreference(
                Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS, owner, Boolean.FALSE.toString()));
    manager.initializeForInstrument(instrument);
    verify(subscriptions)
        .initialize(eq(owner.getId()), eq(INSTRUMENT_ID), eq(false), any(Date.class));
    verify(subscriptions, never()).findByUserAndInstrumentForUpdate(any(), any());
    verify(subscriptions, never()).saveAndFlush(any());
  }

  @Test
  void statusSeparatesSavedSubscriptionFromGlobalEventAndEmailSettings() {
    stubPreference(Preference.NOTIFICATION_BOOKING_CREATED_PREF, true);
    stubPreference(Preference.NOTIFICATION_BOOKING_CANCELLED_PREF, false);
    stubPreference(Preference.BROADCAST_NOTIFICATIONS_BY_EMAIL, false);
    var saved = new BookableItemNotificationSubscription(owner, instrument, true, new Date());
    when(subscriptions.findByUserAndInstruments(owner.getId(), List.of(INSTRUMENT_ID)))
        .thenReturn(List.of(saved));

    var status = manager.get(CONFIGURATION_ID, owner, actor);

    assertTrue(status.enabled());
    assertTrue(status.createdEnabled());
    assertFalse(status.cancelledEnabled());
    assertFalse(status.emailEnabled());
  }

  @Test
  void staleSingleItemUpdatesConflictWithoutChangingTheSavedChoice() {
    var saved = new BookableItemNotificationSubscription(owner, instrument, false, new Date());
    when(subscriptions.findByUserAndInstrumentForUpdate(owner.getId(), INSTRUMENT_ID))
        .thenReturn(Optional.of(saved));

    assertThrows(
        BookingNotificationSubscriptionConflictException.class,
        () -> manager.replace(CONFIGURATION_ID, true, "\"v1-000\"", owner, actor));

    assertFalse(saved.isEnabled());
    verify(subscriptions, never()).saveAndFlush(any());
  }

  @Test
  void compositeTagDistinguishesAbsentDisabledAndEffectiveFlags() {
    assertEquals(
        "\"vabsent-000\"",
        BookingNotificationSubscriptionManager.etag(
            new BookingNotificationSubscriptionManager.Status(1, false, -1, false, false, false)));
    assertEquals(
        "\"v7-000\"",
        BookingNotificationSubscriptionManager.etag(
            new BookingNotificationSubscriptionManager.Status(1, false, 7, false, false, false)));
    assertEquals(
        "\"v7-110\"",
        BookingNotificationSubscriptionManager.etag(
            new BookingNotificationSubscriptionManager.Status(1, true, 7, true, true, false)));
  }

  @Test
  void sysadminReadsOnlyTheirOwnAbsentSubscription() {
    User sysadmin = TestFactory.createAnyUser("notify-admin");
    sysadmin.setId(9L);
    sysadmin.addRole(Role.SYSTEM_ROLE);
    when(featureFlags.isFeatureFlagEnabled(BOOKING_ENABLED, sysadmin)).thenReturn(true);
    when(itemPermissions.resolveAll(any(), eq(sysadmin)))
        .thenReturn(Map.of(CONFIGURATION_ID, BookingAccessTestFixtures.readableAccess()));

    var status = manager.get(CONFIGURATION_ID, sysadmin, sysadmin);
    assertFalse(status.enabled());
    assertEquals(-1, status.version());
    verify(subscriptions).findByUserAndInstruments(sysadmin.getId(), List.of(INSTRUMENT_ID));
    verify(subscriptions, never()).saveAndFlush(any());
  }

  @Test
  void readerCanSaveAnExplicitOffWithoutChangingTheOwnersChoice() {
    User reader = TestFactory.createAnyUser("reader");
    reader.setId(6L);
    when(featureFlags.isFeatureFlagEnabled(BOOKING_ENABLED, reader)).thenReturn(true);
    when(itemPermissions.resolveAll(any(), eq(reader)))
        .thenReturn(Map.of(CONFIGURATION_ID, BookingAccessTestFixtures.readableAccess()));
    when(subscriptions.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

    var status = manager.replace(CONFIGURATION_ID, false, "\"vabsent-000\"", reader, reader);

    assertFalse(status.enabled());
    var captor = ArgumentCaptor.forClass(BookableItemNotificationSubscription.class);
    verify(subscriptions).saveAndFlush(captor.capture());
    assertEquals(reader, captor.getValue().getUser());
    InOrder order = inOrder(permissionGate, instruments, freshAccess, subscriptions);
    order.verify(permissionGate).lockShared();
    order.verify(instruments).lockById(INSTRUMENT_ID);
    order.verify(freshAccess).canReadAll(List.of(configuration.getTarget()), reader.getId());
    order.verify(subscriptions).findByUserAndInstrument(reader.getId(), INSTRUMENT_ID);
  }

  @Test
  void revokedCommittedAccessPreventsWritesEvenWhenOuterSessionAllowsRead() {
    when(freshAccess.canReadAll(any(), eq(owner.getId()))).thenReturn(false);
    assertThrows(
        NotFoundException.class,
        () -> manager.replace(CONFIGURATION_ID, true, "\"vabsent-000\"", owner, actor));
    verify(subscriptions, never()).saveAndFlush(any());
  }

  @Test
  void unsubscribeAllLocksDormantInstrumentRowsInStableOrder() {
    when(subscriptions.findInstrumentIdsByUser(owner.getId())).thenReturn(List.of(20L, 10L));
    when(instruments.lockById(10L)).thenReturn(Optional.empty());
    when(instruments.lockById(20L)).thenReturn(Optional.empty());
    when(subscriptions.unsubscribeEnabledForUser(eq(owner.getId()), any())).thenReturn(2);

    assertEquals(2, manager.unsubscribeAll(owner, actor));

    InOrder inOrder = inOrder(instruments, subscriptions);
    inOrder.verify(instruments).lockById(10L);
    inOrder.verify(instruments).lockById(20L);
    inOrder.verify(subscriptions).unsubscribeEnabledForUser(eq(owner.getId()), any());
  }

  @Test
  void preferencesExposeTheSharedProfileEventChoicesAndEffectiveEmailDelivery() {
    stubPreference(Preference.BOOKING_NOTIFY_OWN_ACTIONS, true);
    stubPreference(Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS, true);
    stubPreference(Preference.NOTIFICATION_BOOKING_CREATED_PREF, false);
    stubPreference(Preference.NOTIFICATION_BOOKING_CANCELLED_PREF, true);
    stubPreference(Preference.BROADCAST_NOTIFICATIONS_BY_EMAIL, false);

    assertEquals(
        new BookingNotificationSubscriptionManager.Preferences(true, true, false, true, false),
        manager.getPreferences(owner, actor));
  }

  @Test
  void replacingPreferencesWritesTheProfileEventChoicesButNotEmailDelivery() {
    stubPreference(Preference.BROADCAST_NOTIFICATIONS_BY_EMAIL, true);

    BookingNotificationSubscriptionManager.Preferences saved =
        manager.replacePreferences(
            new BookingNotificationSubscriptionManager.PreferenceChanges(false, true, true, false),
            owner,
            actor);

    assertEquals(
        new BookingNotificationSubscriptionManager.Preferences(false, true, true, false, true),
        saved);
    verify(userManager)
        .setPreference(
            Preference.BOOKING_AUTO_SUBSCRIBE_NOTIFICATIONS, "false", owner.getUsername());
    verify(userManager)
        .setPreference(Preference.NOTIFICATION_BOOKING_CREATED_PREF, "true", owner.getUsername());
    verify(userManager)
        .setPreference(
            Preference.NOTIFICATION_BOOKING_CANCELLED_PREF, "false", owner.getUsername());
    verify(userManager, never())
        .setPreference(eq(Preference.BROADCAST_NOTIFICATIONS_BY_EMAIL), any(), any());
    verify(subscriptions, never()).saveAndFlush(any());
  }

  @Test
  void preferencesRequireBookingForTheSubject() {
    when(featureFlags.isFeatureFlagEnabled(BOOKING_ENABLED, owner)).thenReturn(false);

    assertThrows(
        NotFoundException.class,
        () ->
            manager.replacePreferences(
                new BookingNotificationSubscriptionManager.PreferenceChanges(
                    true, true, true, true),
                owner,
                actor));
    verify(userManager, never()).setPreference(any(), any(), any());
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void rejectsAnInactiveSubjectOrActor(InactiveUserCase inactive) {
    User inactiveUser = inactive.user();

    assertRejected(inactive, () -> manager.getPreferences(inactiveUser, owner));
    assertRejected(inactive, () -> manager.getPreferences(owner, inactiveUser));
    verify(userManager, never()).getPreferenceForUser(any(), any());
  }

  private void stubPreference(Preference preference, boolean enabled) {
    when(userManager.getPreferenceForUser(owner, preference))
        .thenReturn(new UserPreference(preference, owner, Boolean.toString(enabled)));
  }
}
