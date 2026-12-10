package com.researchspace.webapp.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.testutils.TestFactory;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class DefautLockoutPolicyTest {

  private static final int TIMEOUT = 50;
  private static final int LOCKOUT = 50;

  private User u;
  private DefaultLockoutPolicy policy;

  @BeforeEach
  public void setUp() {
    u = TestFactory.createAnyUser("any");
    policy = new DefaultLockoutPolicy();
    policy.setLockoutDuration(LOCKOUT);
    policy.setMaxFailures(2);
    policy.setTimeout(TIMEOUT);
  }

  @Test
  public void testHandleLockoutOnFailure() throws InterruptedException {
    assertFalse(u.isAccountLocked()); // sanity check

    // locked out after 2 attempts
    policy.handleLockoutOnFailure(u);
    assertFalse(u.isAccountLocked());
    policy.handleLockoutOnFailure(u);
    assertTrue(u.isAccountLocked());
    // logging with right password doesn't unlock yet
    policy.handleLockoutOnSuccess(u);
    assertTrue(u.isAccountLocked());
    assertEquals(2, u.getNumConsecutiveLoginFailures());

    Thread.sleep(TIMEOUT + LOCKOUT + 1); // > max time

    // when lockout timeout is over account should be unlocked and attempts reset
    policy.handleLockoutOnFailure(u);
    assertFalse(u.isAccountLocked());
    assertEquals(1, u.getNumConsecutiveLoginFailures());

    // when providing right password attempts should be reset
    policy.handleLockoutOnSuccess(u);
    assertFalse(u.isAccountLocked());
    assertNull(u.getLoginFailure());
    assertEquals(0, u.getNumConsecutiveLoginFailures());
  }

  @Test
  public void defaultPolicyUnlocksWithinTheTimeTheLoginPageStates() {
    final long statedMinutes = 7;
    final long minuteMillis = 60_000;
    DefaultLockoutPolicy defaults = new DefaultLockoutPolicy();
    for (int i = 0; i < defaults.getMaxFailures(); i++) {
      defaults.handleLockoutOnFailure(u);
    }
    assertTrue(u.isAccountLocked());

    long now = System.currentTimeMillis();
    u.setLoginFailure(new Date(now - statedMinutes * minuteMillis + 5_000));
    assertFalse(defaults.isAfterLockoutTime(u));
    u.setLoginFailure(new Date(now - statedMinutes * minuteMillis - 5_000));
    assertTrue(defaults.isAfterLockoutTime(u));

    String message =
        new MessageSourceUtils(new JsonMessageSource())
            .getMessage("errors.login.lockout.policyDescription");
    assertThat(message).contains("try again in " + statedMinutes + " minutes");
  }
}
