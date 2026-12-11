package com.researchspace.webapp.integrations.clustermarket;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.integrations.clustermarket.client.ClustermarketClient;
import com.researchspace.integrations.clustermarket.service.ClustermarketBusyException;
import com.researchspace.integrations.clustermarket.service.ClustermarketService;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class ClustermarketControllerTest {
  @Mock private ClustermarketClient client;
  @Mock private UserManager userManager;
  @Mock private ClustermarketService clustermarketService;
  @Mock private ClustermarketOAuthService oAuthService;

  @Test
  void busyServiceAnswers503WithCatalogMessage() throws Exception {
    MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(
                new ClustermarketController(
                    client, userManager, clustermarketService, oAuthService, messages))
            .build();
    when(clustermarketService.getBookingDetails(any(), any()))
        .thenThrow(new ClustermarketBusyException(new RejectedExecutionException("full")));

    mockMvc
        .perform(
            put("/apps/clustermarket/bookings/details")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bookingIDs\":\"1,2\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(
            content()
                .string(
                    "Too many Clustermarket requests are waiting. Please try again in a few"
                        + " minutes."));
  }
}
