package com.researchspace.webapp.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.http.MockHttpOutputMessage;
import org.springframework.test.util.ReflectionTestUtils;

class WebConfigMessageConvertersTest {

  private MappingJackson2HttpMessageConverter jsonConverter;

  @BeforeEach
  void extendConverters() {
    jsonConverter = new MappingJackson2HttpMessageConverter();
    List<HttpMessageConverter<?>> converters = new ArrayList<>(List.of(jsonConverter));
    WebConfig config = new WebConfig();
    ReflectionTestUtils.setField(config, "defaultConfig", mock(WebDefaultConfig.class));

    config.extendMessageConverters(converters);
  }

  @Test
  void jsonConverterWritesCompactOutput() throws IOException {
    assertFalse(jsonConverter.getObjectMapper().isEnabled(SerializationFeature.INDENT_OUTPUT));

    MockHttpOutputMessage output = new MockHttpOutputMessage();
    jsonConverter.write(Map.of("a", List.of(1, 2)), MediaType.APPLICATION_JSON, output);

    assertEquals("{\"a\":[1,2]}", output.getBodyAsString(StandardCharsets.UTF_8));
  }

  @Test
  void jsonConverterStillReadsFloatsAsBigDecimal() {
    assertTrue(
        jsonConverter
            .getObjectMapper()
            .isEnabled(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS));
  }
}
