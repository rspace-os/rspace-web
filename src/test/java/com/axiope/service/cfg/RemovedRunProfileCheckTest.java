package com.axiope.service.cfg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

public class RemovedRunProfileCheckTest {

  @Test
  public void startupWithRunProfileFailsWithMessageNamingProd() {
    AnnotationConfigApplicationContext context = contextWithProfile("run");

    IllegalStateException failure = assertThrows(IllegalStateException.class, context::refresh);

    assertThat(failure.getMessage()).contains("'run'", "-Dspring.profiles.active=prod");
  }

  @Test
  public void startupWithProdProfileIsUnaffected() {
    AnnotationConfigApplicationContext context = contextWithProfile("prod");

    assertDoesNotThrow(context::refresh);
    context.close();
  }

  private AnnotationConfigApplicationContext contextWithProfile(String profile) {
    AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    context.getEnvironment().setActiveProfiles(profile);
    context.register(RemovedRunProfileCheck.class);
    return context;
  }
}
