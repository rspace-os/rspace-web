package com.researchspace.api.v1.controller;

import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

public abstract class ApiSearchConfig {

  public abstract MultiValueMap<String, String> toMap();

  /**
   * Query parameters that navigation links must send back exactly as received. Their values are
   * encoded strictly, every reserved character included, whereas {@link #toMap()} values keep
   * characters such as '+' that servers read back as a space.
   *
   * @return parameters to encode strictly; empty by default
   */
  public MultiValueMap<String, String> toOpaqueMap() {
    return new LinkedMultiValueMap<>();
  }
}
