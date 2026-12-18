package com.researchspace.api.v2.controller;

import org.junit.jupiter.api.Test;

class ApiV2ProblemCatalogTest {
  // OpenAPI document text is not a problem message, so it has no title sibling.
  private static final String OPENAPI_TEXT = "api.v2.openapi.";

  @Test
  void everyParameterizedApiMessageHasAStableSiblingTitle() throws Exception {
    ProblemCatalogTitleCheck.assertSiblingTitles(
        key ->
            (key.startsWith("api.v2.") || key.startsWith("errors.api.v2."))
                && !key.startsWith(OPENAPI_TEXT));
  }
}
