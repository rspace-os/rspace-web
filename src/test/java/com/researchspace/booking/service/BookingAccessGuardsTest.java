package com.researchspace.booking.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.Role;
import com.researchspace.model.User;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.Test;

class BookingAccessGuardsTest {

  private static User user(long id) {
    User user = new User("user" + id);
    user.setId(id);
    return user;
  }

  @Test
  void requireSysadminAcceptsOnlyTheSystemRole() {
    User sysadmin = user(1);
    sysadmin.addRole(Role.SYSTEM_ROLE);

    assertDoesNotThrow(() -> BookingAccessGuards.requireSysadmin(sysadmin));
    assertThrows(AuthorizationException.class, () -> BookingAccessGuards.requireSysadmin(user(2)));
    assertThrows(AuthorizationException.class, () -> BookingAccessGuards.requireSysadmin(null));
  }

  @Test
  void requireDirectCallerRejectsDelegatedAndMissingUsers() {
    assertDoesNotThrow(() -> BookingAccessGuards.requireDirectCaller(user(1), user(1)));
    assertThrows(
        AuthorizationException.class,
        () -> BookingAccessGuards.requireDirectCaller(user(1), user(2)));
    assertThrows(
        AuthorizationException.class, () -> BookingAccessGuards.requireDirectCaller(null, user(1)));
    assertThrows(
        AuthorizationException.class, () -> BookingAccessGuards.requireDirectCaller(user(1), null));
  }
}
