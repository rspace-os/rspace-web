package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.apiutils.ApiError;
import com.researchspace.model.User;
import com.researchspace.model.units.RSUnitDef;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * An inverted storage temperature range is rejected with the same 400 error whether the request
 * sends both bounds (checked by the request validator) or one bound that crosses the other bound
 * already stored on the sample or template (checked by the service).
 */
public class SampleStorageTemperatureRangeMVCIT extends API_MVC_InventoryTestBase {

  private static final List<String> MIN_GREATER_THAN_MAX =
      List.of("storageTempMin: Min temperature is greater than max temperature.");
  private static final String BOTH_BOUNDS_INVERTED =
      "{\"storageTempMin\": {\"numericValue\": 10, \"unitId\": 8},"
          + " \"storageTempMax\": {\"numericValue\": 4, \"unitId\": 8}}";
  private static final String MAX_BELOW_STORED_MIN =
      "{\"storageTempMax\": {\"numericValue\": -80, \"unitId\": 8}}";

  private User user;
  private String apiKey;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    user = createInitAndLoginAnyUser();
    apiKey = createNewApiKeyForUser(user);
  }

  @Test
  public void sampleUpdate() throws Exception {
    Long sampleId = createBasicSampleForUser(user).getId();
    ApiSample range = new ApiSample();
    range.setId(sampleId);
    setRangeMinus20To4(range);
    sampleApiMgr.updateApiSample(range, user);

    String url = "/samples/" + sampleId;
    assertMinGreaterThanMax(
        createBuilderForPutWithJSONBody(apiKey, url, user, BOTH_BOUNDS_INVERTED));
    assertMinGreaterThanMax(
        createBuilderForPutWithJSONBody(apiKey, url, user, MAX_BELOW_STORED_MIN));
  }

  @Test
  public void templateUpdate() throws Exception {
    Long templateId = createTemplateWithRangeMinus20To4();

    String url = "/sampleTemplates/" + templateId;
    assertMinGreaterThanMax(
        createBuilderForPutWithJSONBody(apiKey, url, user, BOTH_BOUNDS_INVERTED));
    assertMinGreaterThanMax(
        createBuilderForPutWithJSONBody(apiKey, url, user, MAX_BELOW_STORED_MIN));
  }

  @Test
  public void createFromTemplate() throws Exception {
    Long templateId = createTemplateWithRangeMinus20To4();
    String template = "\"name\": \"from template\", \"templateId\": " + templateId + ", ";

    assertMinGreaterThanMax(
        createBuilderForPostWithJSONBody(
            apiKey, "/samples", user, "{" + template + BOTH_BOUNDS_INVERTED.substring(1)));
    assertMinGreaterThanMax(
        createBuilderForPostWithJSONBody(
            apiKey, "/samples", user, "{" + template + MAX_BELOW_STORED_MIN.substring(1)));
  }

  private Long createTemplateWithRangeMinus20To4() {
    Long templateId = createBasicSampleTemplate(user).getId();
    ApiSampleTemplate range = new ApiSampleTemplate();
    range.setId(templateId);
    setRangeMinus20To4(range);
    sampleApiMgr.updateApiSampleTemplate(range, user);
    return templateId;
  }

  private static void setRangeMinus20To4(ApiSample sample) {
    sample.setStorageTempMin(new ApiQuantityInfo(BigDecimal.valueOf(-20), RSUnitDef.CELSIUS));
    sample.setStorageTempMax(new ApiQuantityInfo(BigDecimal.valueOf(4), RSUnitDef.CELSIUS));
  }

  private void assertMinGreaterThanMax(MockHttpServletRequestBuilder request) throws Exception {
    MvcResult result = mockMvc.perform(request).andExpect(status().isBadRequest()).andReturn();
    ApiError error = getErrorFromJsonResponseBody(result, ApiError.class);
    assertEquals(MIN_GREATER_THAN_MAX, error.getErrors());
  }
}
