package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.researchspace.api.v1.throttling.APIFileUploadThrottler;
import com.researchspace.model.User;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@ActiveProfiles({"dev", "test-block-file-uploads"})
@TestPropertySource(properties = "api.fileuploadRateLimit.enabled=true")
public class GalleryFilestoreUploadRateLimitMVCIT extends API_MVC_TestBase {

  @Configuration
  @Profile({"dev"})
  static class BlockingFileUploadThrottler {
    // @Primary over DevTestAPIConfig's pass-through bean; only the upload throttler blocks
    @Bean
    @Primary
    @Profile({"test-block-file-uploads"})
    APIFileUploadThrottler blockingFileUploadThrottler() {
      return APIFileUploadThrottler.ALWAYS_BLOCK;
    }
  }

  @Test
  public void directUploadToAFilestoreCountsTowardsTheUploadLimit() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("user"));
    String apiKey = createNewApiKeyForUser(user);
    MockMultipartFile file =
        new MockMultipartFile("file", "a.txt", "text/plain", "a".getBytes(StandardCharsets.UTF_8));

    int status =
        mockMvc
            .perform(
                multipart("/api/v1/gallery/filestores/{id}/upload", 1L)
                    .file(file)
                    .principal(createPrincipal(user))
                    .header("apiKey", apiKey))
            .andReturn()
            .getResponse()
            .getStatus();

    assertEquals(TOO_MANY_REQUESTS.value(), status);
  }
}
