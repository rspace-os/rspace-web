package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import com.researchspace.webapp.controller.ServiceLoggerAspct;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.support.DefaultMessageSourceResolvable;

/** The web context's message source delegates to the service context's, which aspects apply to. */
class MessageSourceParentContextTest {

  @Test
  void validationErrorFallsBackFromItsSpecificCodeToTheSharedOne() {
    try (var services = new AnnotationConfigApplicationContext(ServiceContext.class);
        var web = new AnnotationConfigApplicationContext()) {
      web.setParent(services);
      web.register(WebContext.class);
      web.refresh();
      var error =
          new DefaultMessageSourceResolvable(
              new String[] {"errors.required.community.displayName", "errors.required"},
              new Object[] {new DefaultMessageSourceResolvable("label.displayName")});

      assertEquals("Display name is a required field.", web.getMessage(error, Locale.US));
    }
  }

  // Not @Configuration: the application's component scan would add these beans to other tests.
  @EnableAspectJAutoProxy
  static class ServiceContext extends WebContext {
    @Bean
    ServiceLoggerAspct serviceLogger() {
      return new ServiceLoggerAspct();
    }

    @Bean
    LicenseService licenseService() {
      return mock(LicenseService.class);
    }
  }

  static class WebContext {
    @Bean
    JsonMessageSource messageSource() {
      var source = new JsonMessageSource();
      source.setUseCodeAsDefaultMessage(true);
      return source;
    }
  }
}
