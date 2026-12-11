package com.researchspace.integrations.clustermarket.client;

import static com.researchspace.service.IntegrationsHandler.CLUSTERMARKET_APP_NAME;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.researchspace.model.User;
import com.researchspace.model.oauth.UserConnection;
import com.researchspace.service.UserConnectionManager;
import com.researchspace.testutils.TestFactory;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class ClustermarketClientImplTest {

  @Mock private UserConnectionManager userConnectionManager;

  @Test
  void detailsRequestsSendTheStoredToken() {
    ClustermarketClientImpl client =
        new ClustermarketClientImpl(userConnectionManager, 5000, 60000);
    RestTemplate restTemplate = new RestTemplate();
    ReflectionTestUtils.setField(client, "restTemplate", restTemplate);
    ReflectionTestUtils.setField(client, "clustermarketApiUrl", "https://cm.example/api/");
    MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
    User user = TestFactory.createAnyUser("cmUser");
    UserConnection connection = new UserConnection();
    connection.setAccessToken("stored-token");
    when(userConnectionManager.findByUserNameProviderName("cmUser", CLUSTERMARKET_APP_NAME))
        .thenReturn(Optional.of(connection));
    server
        .expect(requestTo("https://cm.example/api/bookings/7"))
        .andExpect(header("Authorization", "Bearer stored-token"))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    server
        .expect(requestTo("https://cm.example/api/equipment/9"))
        .andExpect(header("Authorization", "Bearer stored-token"))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    String token = client.storedAccessToken(user);
    client.getBookingDetails("7", token);
    client.getEquipmentDetails("9", token);

    server.verify();
  }

  @Test
  void readTimeoutApplies() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    HttpServer slowServer =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    slowServer.createContext(
        "/",
        exchange -> {
          try {
            release.await(10, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    slowServer.start();
    try {
      ClustermarketClientImpl client =
          new ClustermarketClientImpl(userConnectionManager, 5000, 500);
      ReflectionTestUtils.setField(
          client,
          "clustermarketApiUrl",
          "http://localhost:" + slowServer.getAddress().getPort() + "/api/");
      long start = System.nanoTime();

      assertThrows(ResourceAccessException.class, () -> client.getBookingDetails("7", "token"));

      assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(2)) < 0);
    } finally {
      release.countDown();
      slowServer.stop(0);
    }
  }
}
