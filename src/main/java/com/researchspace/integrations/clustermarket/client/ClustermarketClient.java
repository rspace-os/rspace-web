package com.researchspace.integrations.clustermarket.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.researchspace.model.User;

public interface ClustermarketClient {
  JsonNode getBookings(User user, String accessToken);

  /**
   * Fetches one booking. Makes an HTTP call only, so it may run on a thread with no database
   * session or Shiro subject.
   */
  JsonNode getBookingDetails(String id, String accessToken);

  /**
   * Fetches one piece of equipment. Makes an HTTP call only, so it may run on a thread with no
   * database session or Shiro subject.
   */
  JsonNode getEquipmentDetails(String id, String accessToken);

  /**
   * @return the user's stored Clustermarket access token, or {@code null} if they have not
   *     connected
   */
  String storedAccessToken(User user);
}
