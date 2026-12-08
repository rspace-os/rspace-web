package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.api.v1.model.ApiBasket;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.model.User;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

public class BasketsApiControllerMVCIT extends API_MVC_InventoryTestBase {

  private User owner;
  private User otherUser;
  private String otherUserApiKey;
  private ApiSampleWithFullSubSamples ownerSample;
  private ApiSampleWithFullSubSamples otherUserSample;
  private ApiBasket ownerBasket;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    owner = createInitAndLoginAnyUser();
    ownerSample = createBasicSampleForUser(owner);
    ownerBasket =
        basketApiMgr.createNewBasket("owner basket", List.of(ownerSample.getGlobalId()), owner);

    otherUser = createInitAndLoginAnyUser();
    otherUserApiKey = createNewApiKeyForUser(otherUser);
    otherUserSample = createBasicSampleForUser(otherUser);
  }

  @Test
  public void ownerCanReadAndListBasketContent() throws Exception {
    String ownerApiKey = createNewApiKeyForUser(owner);
    MvcResult result =
        mockMvc
            .perform(
                createBuilderForGet(
                    API_VERSION.ONE, ownerApiKey, "/baskets/{id}", owner, ownerBasket.getId()))
            .andExpect(status().isOk())
            .andReturn();
    assertEquals(
        "owner basket", mvcUtils.getFromJsonResponseBody(result, ApiBasket.class).getName());

    result =
        mockMvc
            .perform(
                createBuilderForGet(API_VERSION.ONE, ownerApiKey, "/search", owner)
                    .param("parentGlobalId", ownerBasket.getGlobalId()))
            .andExpect(status().isOk())
            .andReturn();
    ApiInventorySearchResult found =
        mvcUtils.getFromJsonResponseBody(result, ApiInventorySearchResult.class);
    assertEquals(ownerSample.getGlobalId(), found.getRecords().get(0).getGlobalId());
  }

  @Test
  public void otherUserCannotReadBasket() throws Exception {
    mockMvc
        .perform(
            createBuilderForGet(
                API_VERSION.ONE, otherUserApiKey, "/baskets/{id}", otherUser, ownerBasket.getId()))
        .andExpect(status().isNotFound());
  }

  @Test
  public void sysadminCannotReadBasket() throws Exception {
    User sysadmin = getSysAdminUser();
    mockMvc
        .perform(
            createBuilderForGet(
                API_VERSION.ONE,
                createNewApiKeyForUser(sysadmin),
                "/baskets/{id}",
                sysadmin,
                ownerBasket.getId()))
        .andExpect(status().isNotFound());
  }

  @Test
  public void otherUserCannotRenameBasket() throws Exception {
    mockMvc
        .perform(
            createBuilderForPutWithJSONBody(
                otherUserApiKey,
                "/baskets/" + ownerBasket.getId(),
                otherUser,
                "{ \"name\": \"renamed by other user\" }"))
        .andExpect(status().isNotFound());

    assertEquals("owner basket", reloadOwnerBasket().getName());
  }

  @Test
  public void otherUserCannotAddItemsToBasket() throws Exception {
    mockMvc
        .perform(
            createBuilderForPostWithJSONBody(
                otherUserApiKey,
                "/baskets/" + ownerBasket.getId() + "/addItems",
                otherUser,
                "{ \"globalIds\": [\"" + otherUserSample.getGlobalId() + "\"] }"))
        .andExpect(status().isNotFound());

    assertEquals(1, reloadOwnerBasket().getItemCount());
  }

  @Test
  public void otherUserCannotRemoveItemsFromBasket() throws Exception {
    mockMvc
        .perform(
            createBuilderForPostWithJSONBody(
                otherUserApiKey,
                "/baskets/" + ownerBasket.getId() + "/removeItems",
                otherUser,
                "{ \"globalIds\": [\"" + ownerSample.getGlobalId() + "\"] }"))
        .andExpect(status().isNotFound());

    assertEquals(1, reloadOwnerBasket().getItemCount());
  }

  @Test
  public void otherUserCannotDeleteBasket() throws Exception {
    mockMvc
        .perform(
            createBuilderForDelete(
                otherUserApiKey, "/baskets/{id}", otherUser, ownerBasket.getId()))
        .andExpect(status().isNotFound());

    assertEquals(ownerBasket.getId(), reloadOwnerBasket().getId());
  }

  @Test
  public void otherUserCannotListBasketContentThroughSearch() throws Exception {
    mockMvc
        .perform(
            createBuilderForGet(API_VERSION.ONE, otherUserApiKey, "/search", otherUser)
                .param("parentGlobalId", ownerBasket.getGlobalId()))
        .andExpect(status().isNotFound());
  }

  @Test
  public void otherUserCannotSearchWithinBasket() throws Exception {
    mockMvc
        .perform(
            createBuilderForGet(API_VERSION.ONE, otherUserApiKey, "/search", otherUser)
                .param("query", "mySample")
                .param("parentGlobalId", ownerBasket.getGlobalId()))
        .andExpect(status().isNotFound());
  }

  private ApiBasket reloadOwnerBasket() {
    return basketApiMgr.getBasketById(ownerBasket.getId(), owner);
  }
}
