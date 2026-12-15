package com.researchspace.apiutils.rest.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.apiutils.ApiError;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;

class RestUtilTest {

  @Test
  void errorResponseThatIsNotAnApiErrorGivesTheDefaultError() {
    HttpServerErrorException proxyError =
        HttpServerErrorException.create(
            HttpStatus.BAD_GATEWAY,
            "Bad Gateway",
            new HttpHeaders(),
            "<html><body>502 Bad Gateway</body></html>".getBytes(StandardCharsets.UTF_8),
            StandardCharsets.UTF_8);

    ApiError error = RestUtil.fromException(proxyError);

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, error.getStatus());
    assertEquals(List.of("The service replied with HTTP 502"), error.getErrors());
  }
}
