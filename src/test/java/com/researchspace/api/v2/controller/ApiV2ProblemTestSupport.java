package com.researchspace.api.v2.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.researchspace.api.v2.json.ApiV2JsonMappers;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

/** Problem rendering and request-body binding for standalone REST API v2 controller tests. */
public final class ApiV2ProblemTestSupport {

  private ApiV2ProblemTestSupport() {}

  /** Messages resolved from the real English catalogs. */
  public static MessageSourceUtils jsonMessages() {
    return new MessageSourceUtils(new JsonMessageSource());
  }

  /** The shared advice with the real catalogs, as production renders problems. */
  public static ApiV2ControllerAdvice problemAdvice() {
    MessageSourceUtils messages = jsonMessages();
    return new ApiV2ControllerAdvice(messages, new ApiV2ProblemFactory(messages));
  }

  /**
   * A body converter configured as production's: decimals bind exactly, so a fractional value sent
   * for an integer field is rejected rather than truncated, and {@code strictTypes} bind with the
   * strict HTTP contract.
   */
  public static MappingJackson2HttpMessageConverter bodyConverter(Class<?>... strictTypes) {
    MappingJackson2HttpMessageConverter converter = new MappingJackson2HttpMessageConverter();
    converter.getObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    ApiV2JsonMappers.register(converter, strictTypes);
    return converter;
  }
}
