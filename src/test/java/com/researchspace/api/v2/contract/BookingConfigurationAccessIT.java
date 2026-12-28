package com.researchspace.api.v2.contract;

import static com.researchspace.testutils.BookingResourceTestFixtures.configureBooking;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import com.researchspace.webapp.controller.MVCTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;

@ApiV2WebIntegrationTest
class BookingConfigurationAccessIT extends MVCTestBase {
  private ApiV2Fixture fixture;
  private final PlatformTransactionManager transactions;

  @Autowired
  BookingConfigurationAccessIT(PlatformTransactionManager transactions) {
    this.transactions = transactions;
  }

  @AfterEach
  void cleanFixture() {
    if (fixture != null) fixture.cleanUp();
  }

  @Test
  void unreadableConfigurationIsHiddenFromSingleAndBulkWrites() throws Exception {
    fixture = ApiV2Fixture.in(wac);
    var mvc = fixture.mockMvc();
    long instrument = fixture.instrument(fixture.user(), fixture.marker());
    long configuration = configureBooking(fixture, instrument, "UTC", fixture.userKey());
    String path = "/api/v2/booking-configurations/" + configuration;
    mvc.perform(
            patch(path)
                .header("apiKey", fixture.otherUserKey())
                .header("If-Match", "\"0\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}"))
        .andExpect(status().isNotFound());
    mvc.perform(delete(path).header("apiKey", fixture.otherUserKey()).header("If-Match", "\"0\""))
        .andExpect(status().isNotFound());
    mvc.perform(
            patch("/api/v2/booking-configurations")
                .queryParam("where", "id=gt=0")
                .header("apiKey", fixture.otherUserKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}"))
        .andExpect(status().isForbidden());
    mvc.perform(get(path).header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(true))
        .andExpect(jsonPath("$.configurationVersion").value(0));
  }
}
