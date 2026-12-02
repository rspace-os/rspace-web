package com.researchspace.api.v2.resource;

import java.util.List;
import org.springframework.core.ExceptionDepthComparator;

/** Finds the error mapping a resource spec applies, for tests of problem translation. */
public final class ApiV2ErrorMappingTestSupport {

  private ApiV2ErrorMappingTestSupport() {}

  /**
   * The mapping production applies to {@code failureType}: among the operation's mappings whose
   * type covers it, the one closest to it in the class hierarchy.
   */
  public static ApiV2ErrorMapping mappingFor(
      ApiV2ResourceSpec<?, ?> spec,
      ResourceOperation operation,
      Class<? extends RuntimeException> failureType) {
    ExceptionDepthComparator comparator = new ExceptionDepthComparator(failureType);
    return mappings(spec, operation).stream()
        .filter(mapping -> mapping.exceptionType().isAssignableFrom(failureType))
        .min((left, right) -> comparator.compare(left.exceptionType(), right.exceptionType()))
        .orElseThrow(
            () ->
                new AssertionError("No " + operation + " mapping covers " + failureType.getName()));
  }

  /**
   * The mapping registered for exactly {@code type}. Use it where a supertype's mapping would hide
   * a missing registration.
   */
  public static ApiV2ErrorMapping registeredFor(
      ApiV2ResourceSpec<?, ?> spec,
      ResourceOperation operation,
      Class<? extends RuntimeException> type) {
    return mappings(spec, operation).stream()
        .filter(mapping -> mapping.exceptionType() == type)
        .findFirst()
        .orElseThrow(
            () ->
                new AssertionError(
                    "No " + operation + " mapping registered for " + type.getName()));
  }

  /** Translates the failure as production does. */
  public static ApiV2ResourceException translate(
      ApiV2ResourceSpec<?, ?> spec, ResourceOperation operation, RuntimeException failure) {
    return mappingFor(spec, operation, failure.getClass()).translate(failure);
  }

  private static List<ApiV2ErrorMapping> mappings(
      ApiV2ResourceSpec<?, ?> spec, ResourceOperation operation) {
    return spec.errorMappings().getOrDefault(operation, List.of());
  }
}
