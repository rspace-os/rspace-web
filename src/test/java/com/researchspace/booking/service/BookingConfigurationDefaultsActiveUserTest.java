package com.researchspace.booking.service;

import static com.researchspace.booking.service.TimeSlotBookingActiveUserTest.assertRejected;
import static com.researchspace.testutils.BookingTestSchedules.hours;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.booking.dao.BookingCalendarPermissionGateDao;
import com.researchspace.booking.dao.BookingConfigurationDefaultsDao;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookingConfigurationDefaults;
import com.researchspace.model.booking.BookingDisplaySettings;
import com.researchspace.model.booking.BookingSchedulingSettings;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

class BookingConfigurationDefaultsActiveUserTest {

  private final BookingConfigurationDefaultsDao dao = mock(BookingConfigurationDefaultsDao.class);
  private final LocalValidatorFactoryBean validator = BookingSettingsTestFixtures.validator();
  private final BookingConfigurationDefaultsManager manager =
      new BookingConfigurationDefaultsManagerImpl(
          dao,
          validator,
          mock(ApplicationEventPublisher.class),
          mock(BookingCalendarPermissionGateDao.class));

  @AfterEach
  void closeValidators() {
    validator.close();
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void readRejectsAnInactiveCaller(InactiveUserCase inactive) {
    assertRejected(inactive, () -> manager.getDefaults(inactive.user()));
    verifyNoInteractions(dao);
  }

  @ParameterizedTest
  @EnumSource(InactiveUserCase.class)
  void updateRejectsAnInactiveSubjectOrActor(InactiveUserCase inactive) {
    User sysadmin = sysadmin(1L);
    assertRejected(inactive, () -> update(inactive.user(), sysadmin));
    assertRejected(inactive, () -> update(sysadmin, inactive.user()));
    verifyNoInteractions(dao);
  }

  @Test
  void delegatedUpdateSucceedsWithTwoDistinctActiveUsers() {
    BookingConfigurationDefaults defaults = BookingSettingsTestFixtures.defaults();
    defaults.setSlotGranularityMinutes(5);
    defaults.setOpeningHours(hours("00:00", "24:00"));
    when(dao.lockSingleton()).thenReturn(Optional.of(defaults));
    when(dao.saveAndFlush(defaults)).thenReturn(defaults);

    assertSame(defaults, update(sysadmin(1L), sysadmin(2L)));
  }

  private BookingConfigurationDefaults update(User subject, User actor) {
    return manager.updateDefaults(
        BookingSchedulingSettings.Patch.empty(),
        BookingDisplaySettings.Patch.empty(),
        0,
        subject,
        actor);
  }

  private static User sysadmin(long id) {
    User sysadmin = InactiveUserCase.active(id);
    when(sysadmin.hasSysadminRole()).thenReturn(true);
    return sysadmin;
  }
}
