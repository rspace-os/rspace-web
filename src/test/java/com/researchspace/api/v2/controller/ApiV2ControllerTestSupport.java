package com.researchspace.api.v2.controller;

import com.researchspace.api.v2.resource.ApiV2ResourceSpec;
import com.researchspace.api.v2.resource.DeletePolicy;
import com.researchspace.api.v2.resource.IdempotencyPolicy;
import com.researchspace.api.v2.resource.MutationPolicy;
import com.researchspace.api.v2.resource.VersionPolicy;
import com.researchspace.maintenance.api.v2.MaintenanceResourceOperations;
import com.researchspace.maintenance.model.ApiV2MaintenanceResource;
import com.researchspace.maintenance.model.ScheduledMaintenance;
import com.researchspace.maintenance.service.MaintenanceManager;
import com.researchspace.service.JsonMessageSource;
import java.util.ArrayList;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.servlet.handler.HandlerExceptionResolverComposite;

final class ApiV2ControllerTestSupport {

  private ApiV2ControllerTestSupport() {}

  static ApiV2ResourceSpec<ScheduledMaintenance, Long> maintenanceSpec(
      MaintenanceManager maintenanceManager) {
    return ApiV2ResourceSpec.builder(
            ApiV2MaintenanceResource.DESCRIPTION,
            new MaintenanceResourceOperations(maintenanceManager),
            Long::valueOf)
        .mutationPolicy(
            new MutationPolicy(
                VersionPolicy.optional("version"), DeletePolicy.HARD, IdempotencyPolicy.NONE))
        .mutationErrors("errors.api.v2.invalidRequest", "errors.api.v2.maintenance.patch")
        .build();
  }

  static ApiV2ControllerAdvice problemAdvice() {
    return ApiV2ProblemTestSupport.problemAdvice();
  }

  static void registerPreHandlerProblems(MockMvc mvc) {
    // Standalone MVC omits WebConfig's resolver for errors raised before handler selection.
    var composite =
        mvc.getDispatcherServlet()
            .getWebApplicationContext()
            .getBean(HandlerExceptionResolverComposite.class);
    var resolvers = new ArrayList<>(composite.getExceptionResolvers());
    resolvers.add(
        0, new ApiV2PreHandlerProblemResolver(problemAdvice(), bodyConverter().getObjectMapper()));
    composite.setExceptionResolvers(resolvers);
  }

  static MappingJackson2HttpMessageConverter bodyConverter() {
    return ApiV2ProblemTestSupport.bodyConverter();
  }

  static LocalValidatorFactoryBean jsonValidator() {
    LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
    validator.setValidationMessageSource(new JsonMessageSource());
    validator.afterPropertiesSet();
    return validator;
  }
}
