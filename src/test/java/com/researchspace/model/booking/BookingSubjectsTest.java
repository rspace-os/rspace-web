package com.researchspace.model.booking;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import org.junit.jupiter.api.Test;

class BookingSubjectsTest {

  @Test
  void onlyAnEnabledUnlockedUserIsActive() {
    User active = new User("active");
    active.setEnabled(true);
    User disabled = new User("disabled");
    disabled.setEnabled(false);
    User locked = new User("locked");
    locked.setEnabled(true);
    locked.setAccountLocked(true);

    assertTrue(BookingSubjects.isActive(active));
    assertFalse(BookingSubjects.isActive(null));
    assertFalse(BookingSubjects.isActive(disabled));
    assertFalse(BookingSubjects.isActive(locked));
  }
}
