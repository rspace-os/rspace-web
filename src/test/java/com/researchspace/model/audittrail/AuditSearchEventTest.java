package com.researchspace.model.audittrail;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.core.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class AuditSearchEventTest {

  Person user;
  Object input;

  @BeforeEach
  public void setUp() {
    user = TestFactory.createAnyUser("any");
    input = new Object();
  }

  @Test
  public void testAuditSearchEventThrowsIAEIfPagCritIsNull() {
    assertThrows(IllegalArgumentException.class, () -> new AuditSearchEvent(user, input, null));
  }
}
