package com.researchspace.api.v1.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;

public class InventoryVersionHistoryApiControllerMVCIT extends API_MVC_InventoryTestBase {

  private User owner;
  private String ownerApiKey;

  @BeforeEach
  public void setup() throws Exception {
    owner = createInitAndLoginAnyUser();
    ownerApiKey = createNewApiKeyForUser(owner);
  }

  @Test
  public void ownerGetsVersionSummariesOfASample() throws Exception {
    ApiSampleWithFullSubSamples sample = createBasicSampleForUser(owner);

    JsonNode body = versionHistory(owner, ownerApiKey, "SA" + sample.getId(), status().isOk());

    assertEquals(1, body.path("revisionsCount").asInt());
    JsonNode revision = body.path("revisions").get(0);
    assertThat(fieldNames(revision)).containsExactly("revisionId", "revisionType", "record");
    assertEquals("ADD", revision.path("revisionType").asText());
    JsonNode record = revision.path("record");
    assertThat(fieldNames(record))
        .containsExactly("version", "lastModified", "modifiedBy", "modifiedByFullName");
    assertEquals(1, record.path("version").asLong());
    assertEquals(owner.getUsername(), record.path("modifiedBy").asText());
    assertEquals(owner.getFullName(), record.path("modifiedByFullName").asText());
    assertThat(record.path("lastModified").asText()).isNotBlank();
  }

  @Test
  public void limitedReadUserGetsVersionSummariesLikeRevisions() throws Exception {
    User reader = createInitAndLoginAnyUser();
    String readerApiKey = createNewApiKeyForUser(reader);
    createGroupForUsersWithDefaultPi(owner);
    Group readerGroup = createGroupForUsersWithDefaultPi(reader);
    // the reader can read the container, so only limited-read the owner's subsample inside it
    ApiContainer sharedContainer =
        createBasicContainerForUser(owner, "shared", List.of(readerGroup));
    ApiSubSample subSample = createBasicSampleForUser(owner).getSubSamples().get(0);
    moveSubSampleIntoListContainer(subSample.getId(), sharedContainer.getId(), owner);
    logoutAndLoginAs(reader);

    this.mockMvc
        .perform(
            createBuilderForInventoryGet(
                API_VERSION.ONE,
                readerApiKey,
                "/subSamples/" + subSample.getId() + "/revisions",
                reader))
        .andExpect(status().isOk());
    JsonNode body = versionHistory(reader, readerApiKey, "SS" + subSample.getId(), status().isOk());
    assertThat(body.path("revisions").size()).isPositive();
  }

  @Test
  public void malformedVersionedOrNonInventoryGlobalIdsAreBadRequests() throws Exception {
    ApiSampleWithFullSubSamples sample = createBasicSampleForUser(owner);

    for (String globalId : List.of("XX1", "SA", "SA" + sample.getId() + "v1", "SD1", "GL1")) {
      versionHistory(owner, ownerApiKey, globalId, status().isBadRequest());
    }
  }

  @Test
  public void templatesAndBenchesAreFoundByTheirOwnPrefix() throws Exception {
    ApiSampleTemplate template = createBasicSampleTemplate(owner);
    Long workbenchId = containerApiMgr.getWorkbenchIdForUser(owner);

    versionHistory(owner, ownerApiKey, "IT" + template.getId(), status().isOk());
    versionHistory(owner, ownerApiKey, "BE" + workbenchId, status().isOk());
  }

  @Test
  public void missingMismatchedAndDeniedRecordsGetTheSameNotFoundError() throws Exception {
    ApiSampleWithFullSubSamples sample = createBasicSampleForUser(owner);
    ApiSampleTemplate template = createBasicSampleTemplate(owner);
    Long workbenchId = containerApiMgr.getWorkbenchIdForUser(owner);
    long missingId = Long.MAX_VALUE;
    User stranger = createInitAndLoginAnyUser();
    String strangerApiKey = createNewApiKeyForUser(stranger);

    JsonNode denied =
        versionHistory(stranger, strangerApiKey, "SA" + sample.getId(), status().isNotFound());
    String expectedMessage = messageWithoutId(denied, sample.getId());
    logoutAndLoginAs(owner);
    Map<String, Long> ownerRequests = new LinkedHashMap<>();
    for (String prefix : List.of("SA", "IT", "SS", "IC", "BE", "IN", "NT")) {
      ownerRequests.put(prefix + missingId, missingId);
    }
    ownerRequests.put("IT" + sample.getId(), sample.getId());
    ownerRequests.put("SA" + template.getId(), template.getId());
    ownerRequests.put("IC" + workbenchId, workbenchId);

    for (Map.Entry<String, Long> request : ownerRequests.entrySet()) {
      JsonNode error = versionHistory(owner, ownerApiKey, request.getKey(), status().isNotFound());
      assertEquals(
          denied.path("internalCode").asInt(),
          error.path("internalCode").asInt(),
          request.getKey());
      assertEquals(expectedMessage, messageWithoutId(error, request.getValue()), request.getKey());
    }
  }

  private static String messageWithoutId(JsonNode error, Long id) {
    String message = error.path("message").asText();
    String idInMessage = "[" + id + "]";
    assertThat(message).contains(idInMessage);
    return message.replace(idInMessage, "[{id}]");
  }

  private JsonNode versionHistory(User user, String apiKey, String globalId, ResultMatcher status)
      throws Exception {
    MvcResult result =
        this.mockMvc
            .perform(
                createBuilderForInventoryGet(
                    API_VERSION.ONE, apiKey, "/versionHistory/" + globalId, user))
            .andExpect(status)
            .andReturn();
    if (result.getResponse().getStatus() == 200) {
      assertNull(result.getResolvedException());
    }
    return new ObjectMapper().readTree(result.getResponse().getContentAsString());
  }

  private static List<String> fieldNames(JsonNode node) {
    List<String> names = new ArrayList<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
