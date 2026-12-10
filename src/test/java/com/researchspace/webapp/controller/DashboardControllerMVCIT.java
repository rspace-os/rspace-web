package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.researchspace.model.User;
import com.researchspace.model.comms.Communication;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.ModelAndView;

public class DashboardControllerMVCIT extends MVCTestBase {

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  public void loginAndListDashboard() throws Exception {
    setUpLoginAsPIUserAndCreateADocument();

    // now lists dashboard
    this.mockMvc
        .perform(get("/dashboard").principal(mockPrincipal))
        .andExpect(status().isOk())
        .andExpect(model().attributeExists("paginationList", "notificationList", "timeOfListing"));
  }

  /**
   * Reference: RSPAC-438
   *
   * @throws Exception
   */
  @Test
  public void listNotifications() throws Exception {

    User sender = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);

    // now lists notifications
    this.mockMvc
        .perform(get("/dashboard/ajax/listNotifications").principal(sender::getUsername))
        .andExpect(status().isOk())
        .andExpect(model().attributeExists("paginationList", "notificationList", "timeOfListing"));
  }

  @ParameterizedTest
  @CsvSource({
    "/dashboard/ajax/listNotifications,dashboard/notifications_ajax",
    "/dashboard/ajax/allMessages,dashboard/messages_ajax",
    "/dashboard/ajax/listMyRequests,dashboard/myrequests_ajax",
    "/dashboard,dashboard/dashboard"
  })
  public void jspControllersRenderExpectedHtmlView(String path, String expectedView)
      throws Exception {
    User sender = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);

    this.mockMvc
        .perform(get(path).principal(sender::getUsername).accept(MediaType.TEXT_HTML))
        .andExpect(status().isOk())
        .andExpect(view().name(expectedView));
  }

  @ParameterizedTest
  @CsvSource({
    "/dashboard/ajax/listNotifications,dashboard/notifications_ajax",
    "/dashboard/ajax/allMessages,dashboard/messages_ajax",
    "/dashboard/ajax/listMyRequests,dashboard/myrequests_ajax",
    "/dashboard,dashboard/dashboard"
  })
  public void jspControllersPreferHtmlForAxiosAcceptHeader(String path, String expectedView)
      throws Exception {
    User sender = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);

    this.mockMvc
        .perform(
            get(path)
                .principal(sender::getUsername)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN, MediaType.ALL))
        .andExpect(forwardedUrl("/WEB-INF/pages/" + expectedView + ".jsp"));
  }

  /**
   * Reference: RSPAC-438
   *
   * @throws Exception
   */
  @Test
  public void listMessagesTest() throws Exception {

    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();

    logoutAndLoginAs(sender);
    sendSimpleMessage(sender, "Hi there !", target);
    logoutAndLoginAs(target);
    MvcResult result =
        this.mockMvc
            .perform(get("/dashboard/ajax/allMessages").principal(target::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andExpect(
                model().attributeExists("paginationList", "messages", "timeOfListing", "user"))
            .andReturn();
    assertNResults(result, 1);
  }

  /**
   * Reference: RSPAC-438
   *
   * @throws Exception
   */
  @Test
  public void listMessagesTest2() throws Exception {

    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();

    for (int i = 0; i < 10; i++) {
      logoutAndLoginAs(sender);
      sendSimpleMessage(sender, "Hi there ! Message (" + i + ")", target);
      logoutAndLoginAs(target);
      MvcResult result =
          this.mockMvc
              .perform(get("/dashboard/ajax/allMessages").principal(target::getUsername))
              .andExpect(status().is2xxSuccessful())
              .andExpect(
                  model().attributeExists("paginationList", "messages", "timeOfListing", "user"))
              .andReturn();
      assertNResults(result, i + 1);
    }
  }

  /**
   * Reference: RSPAC-438
   *
   * @throws Exception
   */
  @Test
  public void listMessagesTest3() throws Exception {

    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);

    for (int i = 0; i <= 10; i++) {
      sendSimpleMessage(sender, "Hi there ! Message (" + i + ")", target);
    }

    logoutAndLoginAs(target);
    MvcResult result =
        this.mockMvc
            .perform(get("/dashboard/ajax/allMessages").principal(target::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andExpect(
                model().attributeExists("paginationList", "messages", "timeOfListing", "user"))
            .andReturn();
    assertNResults(result, 10);
  }

  @Test
  public void listSentRequestTest1() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);

    Folder rootFolder = folderMgr.getRootRecordForUser(sender, sender);
    RSForm form = createAnyForm(sender);
    StructuredDocument doc = createDocumentInFolder(rootFolder, form, sender);
    sendSharedRecordRequest(sender, doc, "read", target);

    MvcResult result =
        this.mockMvc
            .perform(get("/dashboard/ajax/listMyRequests").principal(sender::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andExpect(
                model().attributeExists("paginationList", "messages", "timeOfListing", "user"))
            .andReturn();
    assertNResults(result, 1);
  }

  @Test
  public void listSentRequestTest2() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);

    Folder rootFolder = folderMgr.getRootRecordForUser(sender, sender);

    for (int i = 0; i <= 10; i++) {
      RSForm form = createAnyForm(sender);
      StructuredDocument doc = createDocumentInFolder(rootFolder, form, sender);
      sendSharedRecordRequest(sender, doc, "read", target);
    }

    MvcResult result =
        this.mockMvc
            .perform(get("/dashboard/ajax/listMyRequests").principal(sender::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andExpect(
                model().attributeExists("paginationList", "messages", "timeOfListing", "user"))
            .andReturn();
    assertNResults(result, 10);
  }

  @Test
  public void listMessagesByType() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);
    sendSimpleMessage(sender, "hello", target);

    // now login as target and get ALL message listing:
    logoutAndLoginAs(target);
    MvcResult result =
        this.mockMvc
            .perform(get("/dashboard/ajax/allMessages").principal(target::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNResults(result, 1);

    // now we'll use an optional filter to include msg:
    result =
        this.mockMvc
            .perform(get("/dashboard/ajax/specialMessages").principal(target::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andExpect(jsonPath("$.data.length()").value(0))
            .andReturn();
  }

  @Test
  public void dashboardBadgeTotalsCountAllPages() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User recipient = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);
    for (int i = 0; i < 11; i++) {
      communicationMgr.doCreateNotification(
          NotificationType.PROCESS_COMPLETED,
          sender.getUsername(),
          null,
          Set.of(recipient),
          "n",
          "n");
      sendSimpleMessage(sender, "m", recipient);
    }
    logoutAndLoginAs(recipient);
    Map<String, Object> model =
        mockMvc
            .perform(get("/dashboard").principal(recipient::getUsername))
            .andExpect(status().isOk())
            .andReturn()
            .getModelAndView()
            .getModel();
    assertEquals(11L, model.get("notificationTotal"));
    assertEquals(11L, model.get("receivedMessageTotal"));
    assertThat((List<?>) model.get("notificationList")).hasSize(10);
    assertThat((List<?>) model.get("messages")).hasSize(10);
  }

  @Test
  public void listingsPastTheLastPageShowTheLastPage() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User recipient = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);
    for (int i = 0; i < 11; i++) {
      communicationMgr.doCreateNotification(
          NotificationType.PROCESS_COMPLETED,
          sender.getUsername(),
          null,
          Set.of(recipient),
          "n",
          "n");
      sendSimpleMessage(sender, "m", recipient);
    }
    logoutAndLoginAs(recipient);

    Map<String, Object> notifications =
        getModel("/dashboard/ajax/listNotifications?pageNumber=2", recipient);
    assertThat((List<?>) notifications.get("notificationList")).hasSize(1);
    assertThat((String) notifications.get("notificationListingUrl"))
        .startsWith("/dashboard/ajax/listNotifications?pageNumber=1&");

    Map<String, Object> messages = getModel("/dashboard/ajax/allMessages?pageNumber=2", recipient);
    assertThat((List<?>) messages.get("messages")).hasSize(1);
    assertThat((String) messages.get("receivedMessageListingUrl"))
        .startsWith("/dashboard/ajax/allMessages?pageNumber=1&");
  }

  @Test
  public void sentRequestTotalCountsAllPages() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User target = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);
    Folder rootFolder = folderMgr.getRootRecordForUser(sender, sender);
    for (int i = 0; i < 11; i++) {
      StructuredDocument doc = createDocumentInFolder(rootFolder, createAnyForm(sender), sender);
      sendSharedRecordRequest(sender, doc, "read", target);
    }

    assertEquals(11L, getModel("/dashboard", sender).get("sentRequestTotal"));

    Map<String, Object> pastEnd = getModel("/dashboard/ajax/listMyRequests?pageNumber=2", sender);
    assertEquals(11L, pastEnd.get("sentRequestTotal"));
    assertThat((List<?>) pastEnd.get("messages")).hasSize(1);
    assertThat((String) pastEnd.get("sentRequestListingUrl"))
        .startsWith("/dashboard/ajax/listMyRequests?pageNumber=1&");
  }

  @Test
  public void repliesOverTheMessageLimitAreRejected() throws Exception {
    User sender = createInitAndLoginAnyUser();
    User recipient = createInitAndLoginAnyUser();
    logoutAndLoginAs(sender);
    Long messageId = sendSimpleMessage(sender, "hello", recipient).getId();
    logoutAndLoginAs(recipient);
    String tooLong = "a".repeat(Communication.MESSAGE_COLUMN_LENGTH + 1);

    mockMvc
        .perform(
            post("/dashboard/ajax/messageReply")
                .principal(recipient::getUsername)
                .param("messageOrRequestId", messageId + "")
                .param("message", tooLong))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.errorMsg.errorMessages[0]").isNotEmpty());
    mockMvc
        .perform(
            post("/dashboard/ajax/messageStatus")
                .principal(recipient::getUsername)
                .param("messageOrRequestId", messageId + "")
                .param("status", "COMPLETED")
                .param("optionalMessage", tooLong))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.errorMsg.errorMessages[0]").isNotEmpty());

    assertEquals(0L, getModel("/dashboard/ajax/allMessages", sender).get("receivedMessageTotal"));
    assertEquals(
        1L, getModel("/dashboard/ajax/allMessages", recipient).get("receivedMessageTotal"));

    mockMvc
        .perform(
            post("/dashboard/ajax/messageReply")
                .principal(recipient::getUsername)
                .param("messageOrRequestId", messageId + "")
                .param("message", tooLong.substring(1)))
        .andExpect(jsonPath("$.data").value("Success"));
  }

  /**
   * The request's orderBy would go into each listing URL (data-listing-url). Unknown sort keys are
   * rejected before the listing is built, so a hostile value never reaches the page.
   */
  @Test
  public void listingsRejectHostileOrderBy() throws Exception {
    User user = createInitAndLoginAnyUser();
    logoutAndLoginAs(user);
    String orderBy = "x\"><img src=y onerror=alert(1)>";
    Map<String, String> urlAttributes =
        Map.of(
            "/dashboard/ajax/listNotifications", "notificationListingUrl",
            "/dashboard/ajax/allMessages", "receivedMessageListingUrl",
            "/dashboard/ajax/listMyRequests", "sentRequestListingUrl");
    for (Map.Entry<String, String> listing : urlAttributes.entrySet()) {
      ModelAndView mav =
          mockMvc
              .perform(get(listing.getKey()).param("orderBy", orderBy).principal(user::getUsername))
              .andReturn()
              .getModelAndView();
      assertEquals(ControllerExceptionHandler.NON_AJAX_ERROR_VIEW_NAME, mav.getViewName());
      assertNull(mav.getModel().get(listing.getValue()));
    }
  }

  private Map<String, Object> getModel(String url, User user) throws Exception {
    return mockMvc
        .perform(get(url).principal(user::getUsername))
        .andExpect(status().isOk())
        .andReturn()
        .getModelAndView()
        .getModel();
  }

  private void assertNResults(MvcResult result, int expectedResults) {
    List<MessageOrRequest> messagesList =
        (List<MessageOrRequest>) result.getModelAndView().getModelMap().get("messages");
    assertThat(messagesList).hasSize(expectedResults);
  }
}
