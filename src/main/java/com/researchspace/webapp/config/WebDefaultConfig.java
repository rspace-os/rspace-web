package com.researchspace.webapp.config;

import com.researchspace.api.v1.controller.ApiAuthenticationInterceptor;
import com.researchspace.api.v1.controller.ApiPermissiveCorsInterceptor;
import com.researchspace.api.v1.controller.CSVApiErrorMessageConverter;
import com.researchspace.api.v1.controller.SuperCSVMessageConverter;
import com.researchspace.auth.TimezoneAdjuster;
import com.researchspace.auth.TimezoneAdjusterImpl;
import com.researchspace.properties.PropertyHolder;
import com.researchspace.webapp.controller.BrowserCacheAdviceInterceptor;
import com.researchspace.webapp.controller.ControllerExceptionHandler;
import com.researchspace.webapp.controller.IControllerExceptionHandler;
import com.researchspace.webapp.controller.LoggingInterceptor;
import com.researchspace.webapp.controller.PerformanceLoggingInterceptor;
import com.researchspace.webapp.controller.ProductAndPropertyAnnotationInterceptor;
import com.researchspace.webapp.controller.TimezoneInterceptor;
import com.researchspace.webapp.filter.OriginRefererCheckingInterceptor;
import com.researchspace.webapp.filter.PublishingDisabledInterceptor;
import com.researchspace.webapp.integrations.wopi.WopiProofKeyValidationInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for Controller-layer beans that nevertheless can be created in a normal (non-web)
 * applicationContext
 */
@Configuration
public class WebDefaultConfig {

  @Autowired PropertyHolder properties;

  @Bean
  public IControllerExceptionHandler controllerExceptionHandler() {
    return new ControllerExceptionHandler();
  }

  @Bean
  SuperCSVMessageConverter csvConverter() {
    return new SuperCSVMessageConverter();
  }

  @Bean
  CSVApiErrorMessageConverter csvApiErrorConverter() {
    return new CSVApiErrorMessageConverter();
  }

  @Bean
  ApiAuthenticationInterceptor apiAuthenticationInterceptor() {
    return new ApiAuthenticationInterceptor();
  }

  @Bean
  PerformanceLoggingInterceptor performanceLoggingInterceptor() {
    return new PerformanceLoggingInterceptor(properties.getSlowLogThreshold());
  }

  @Bean
  ApiPermissiveCorsInterceptor apiPermissiveCorsInterceptor() {
    return new ApiPermissiveCorsInterceptor();
  }

  @Bean
  OriginRefererCheckingInterceptor originRefererCheckingInterceptor() {
    return new OriginRefererCheckingInterceptor();
  }

  @Bean
  PublishingDisabledInterceptor publishingDisabledInterceptor() {
    return new PublishingDisabledInterceptor();
  }

  @Bean
  ProductAndPropertyAnnotationInterceptor productAndPropertyAnnotationInterceptor() {
    return new ProductAndPropertyAnnotationInterceptor();
  }

  @Bean
  LoggingInterceptor loggingInterceptor() {
    return new LoggingInterceptor();
  }

  @Bean
  BrowserCacheAdviceInterceptor browserCacheAdviceInterceptor() {
    return new BrowserCacheAdviceInterceptor();
  }

  @Bean
  TimezoneInterceptor timezoneInterceptor() {
    return new TimezoneInterceptor();
  }

  @Bean
  TimezoneAdjuster TimezoneAdjuster() {
    return new TimezoneAdjusterImpl();
  }

  @Bean
  WopiProofKeyValidationInterceptor wopiProofKeyValidationInterceptor() {
    return new WopiProofKeyValidationInterceptor();
  }
}
