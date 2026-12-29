package com.researchspace.booking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.service.resourceaccess.ResolvedResourceAccess;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.Test;

class BookingItemPermissionsMutationTest {

  private static final IllegalStateException UNREADABLE = new IllegalStateException("hidden");

  private static ResolvedResourceAccess access(String... capabilities) {
    return new ResolvedResourceAccess(Optional.empty(), Set.of(capabilities), List.of());
  }

  @Test
  void missingReadThrowsTheOperationsOwnFailure() {
    var thrown =
        assertThrows(
            IllegalStateException.class,
            () ->
                BookingItemPermissions.requireForMutation(
                    ResolvedResourceAccess.none(),
                    BookingResourceRoleScheme.CREATE_BOOKING,
                    () -> UNREADABLE));
    assertSame(UNREADABLE, thrown);
  }

  @Test
  void readerWithoutTheCapabilityIsForbidden() {
    ResolvedResourceAccess reader = access(BookingResourceRoleScheme.READ_RESOURCE);

    var thrown =
        assertThrows(
            AuthorizationException.class,
            () ->
                BookingItemPermissions.requireForMutation(
                    reader, BookingResourceRoleScheme.CREATE_BOOKING, () -> UNREADABLE));
    assertEquals("errors.api.v2.forbidden", thrown.getMessage());
  }

  @Test
  void readerWithTheCapabilityPasses() {
    ResolvedResourceAccess booker =
        access(BookingResourceRoleScheme.READ_RESOURCE, BookingResourceRoleScheme.CREATE_BOOKING);

    assertSame(
        booker,
        BookingItemPermissions.requireForMutation(
            booker, BookingResourceRoleScheme.CREATE_BOOKING, () -> UNREADABLE));
  }
}
