package com.researchspace.api.v2.contract;

import static com.researchspace.testutils.BookingResourceTestFixtures.configureBooking;
import static com.researchspace.testutils.BookingResourceTestFixtures.enableBookings;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.booking.dao.BookingConfigurationDao;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.inventory.InventoryRecord.InventorySharingMode;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

/**
 * HTTP acceptance contract for booking-configuration and booking creation authorization and the
 * Active/Archived lifecycle.
 */
@ApiV2WebIntegrationTest
class BookingConfigurationLifecycleMVCIT {

  private static final long MISSING_INSTRUMENT_ID = Long.MAX_VALUE;

  private final WebApplicationContext context;
  private final InstrumentDao instrumentDao;
  private final BookingConfigurationDao configurationDao;
  private final InventoryPermissionUtils inventoryPermissions;
  private final TransactionTemplate transactions;

  @Autowired
  BookingConfigurationLifecycleMVCIT(
      WebApplicationContext context,
      InstrumentDao instrumentDao,
      BookingConfigurationDao configurationDao,
      InventoryPermissionUtils inventoryPermissions,
      PlatformTransactionManager transactionManager) {
    this.context = context;
    this.instrumentDao = instrumentDao;
    this.configurationDao = configurationDao;
    this.inventoryPermissions = inventoryPermissions;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  private final ObjectMapper objectMapper = new ObjectMapper();
  private ApiV2Fixture fixture;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    fixture = ApiV2Fixture.in(context);
    mockMvc = fixture.mockMvc();
  }

  @AfterEach
  void tearDown() {
    fixture.cleanUp();
  }

  @ParameterizedTest(name = "{0} non-owner is denied on {1}")
  @CsvSource({
    "OWNER_ONLY, /api/v2/booking-configurations",
    "OWNER_ONLY, /api/v2/booking-configurations/bulk",
    "OWNER_GROUPS, /api/v2/booking-configurations",
    "OWNER_GROUPS, /api/v2/booking-configurations/bulk"
  })
  void readerOrEditorNonOwnerCannotCreateConfiguration(
      InventorySharingMode sharingMode, String path) throws Exception {
    long instrumentId = instrumentVisibleToNonOwner(sharingMode);
    String document = configurationDocument(instrumentId);
    String body = path.endsWith("/bulk") ? "{\"docs\":[" + document + "]}" : document;

    mockMvc
        .perform(
            post(path)
                .header("apiKey", fixture.otherUserKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("errors.api.v2.forbidden"));
    assertNoConfiguration(instrumentId);
  }

  @Test
  void mixedOwnershipBulkCreationPersistsNothing() throws Exception {
    long otherInstrumentId = instrumentVisibleToNonOwner(InventorySharingMode.OWNER_GROUPS);
    long ownedInstrumentId = fixture.instrument(fixture.otherUser(), fixture.marker() + "-owned");

    mockMvc
        .perform(
            post("/api/v2/booking-configurations/bulk")
                .header("apiKey", fixture.otherUserKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"docs\":["
                        + configurationDocument(ownedInstrumentId)
                        + ","
                        + configurationDocument(otherInstrumentId)
                        + "]}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("errors.api.v2.forbidden"));
    assertNoConfiguration(ownedInstrumentId);
    assertNoConfiguration(otherInstrumentId);
  }

  @Test
  void unreadableTargetIsAnsweredLikeAMissingOne() throws Exception {
    long unreadableId = instrumentHiddenFromOtherUser();

    String unreadable = createAsOtherUser(configurationDocument(unreadableId));
    String missing = createAsOtherUser(configurationDocument(MISSING_INSTRUMENT_ID));

    assertEquals(missing, unreadable);
    assertNoConfiguration(unreadableId);
  }

  @Test
  void bookingOnAnUnreadableTargetIsAnsweredLikeAMissingOne() throws Exception {
    long unreadableId = instrumentHiddenFromOtherUser();
    configureBooking(fixture, unreadableId, "UTC", fixture.userKey());

    String unreadable = bookAsOtherUser(unreadableId);
    String missing = bookAsOtherUser(MISSING_INSTRUMENT_ID);

    assertEquals(missing, unreadable);
  }

  @Test
  void sysadminCanCreateConfigurationForAnotherOwnersInstrument() throws Exception {
    long instrumentId = fixture.instrument(fixture.user(), fixture.marker());
    long configurationId = configureBooking(fixture, instrumentId, "UTC", fixture.sysadminKey());

    transactions.executeWithoutResult(
        ignored ->
            assertEquals(
                configurationId,
                configurationDao
                    .findByTarget(
                        new BookableTargetReference(BookableTargetType.INSTRUMENT, instrumentId))
                    .orElseThrow()
                    .getId()
                    .longValue()));
  }

  @Test
  void archiveRestoreAndPermanentDeleteHonorStateVersionAndActorRules() throws Exception {
    User owner = fixture.user();
    long instrumentId = fixture.instrument(owner, fixture.marker());
    long configurationId = configureBooking(fixture, instrumentId, "UTC", fixture.userKey());
    String configurationPath = "/api/v2/booking-configurations/" + configurationId;

    MvcResult active =
        mockMvc
            .perform(get(configurationPath).header("apiKey", fixture.userKey()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("ACTIVE"))
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
            .andReturn();

    long bookingId = createBooking(instrumentId);
    mockMvc
        .perform(get(configurationPath + "/audit").header("apiKey", fixture.userKey()))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(configurationPath + "/audit").header("apiKey", fixture.otherUserKey()))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            post(configurationPath + "/calendar-subscription").header("apiKey", fixture.userKey()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.active").value(true));

    mockMvc
        .perform(
            patch(configurationPath)
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, active.getResponse().getHeader(HttpHeaders.ETAG))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"state\":\"ARCHIVED\"}"))
        .andExpect(status().isConflict());
    mockMvc
        .perform(
            delete(configurationPath)
                .queryParam("permanent", "true")
                .header("apiKey", fixture.sysadminKey()))
        .andExpect(status().isPreconditionRequired());
    mockMvc
        .perform(
            post(configurationPath + "/archive")
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, active.getResponse().getHeader(HttpHeaders.ETAG)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            post(configurationPath + "/unarchive")
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, active.getResponse().getHeader(HttpHeaders.ETAG)))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(delete(configurationPath).header("apiKey", fixture.userKey()))
        .andExpect(status().isPreconditionRequired());
    mockMvc
        .perform(
            delete(configurationPath)
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, "\"99\""))
        .andExpect(status().isPreconditionFailed());
    mockMvc
        .perform(
            delete(configurationPath)
                .header("apiKey", fixture.otherUserKey())
                .header(HttpHeaders.IF_MATCH, active.getResponse().getHeader(HttpHeaders.ETAG)))
        .andExpect(status().isNotFound());

    MvcResult archived =
        mockMvc
            .perform(
                delete(configurationPath)
                    .header("apiKey", fixture.userKey())
                    .header(HttpHeaders.IF_MATCH, active.getResponse().getHeader(HttpHeaders.ETAG)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("ARCHIVED"))
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
            .andReturn();

    mockMvc
        .perform(
            delete(configurationPath)
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, archived.getResponse().getHeader(HttpHeaders.ETAG)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.state").value("ARCHIVED"))
        .andExpect(header().string(HttpHeaders.ETAG, "\"1\""));

    mockMvc
        .perform(get(configurationPath).header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.state").value("ARCHIVED"));
    mockMvc
        .perform(
            get(configurationPath + "/calendar-subscription").header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(false));
    mockMvc
        .perform(
            post(configurationPath + "/calendar-subscription").header("apiKey", fixture.userKey()))
        .andExpect(status().isConflict());
    mockMvc
        .perform(
            patch(configurationPath)
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, archived.getResponse().getHeader(HttpHeaders.ETAG))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}"))
        .andExpect(status().isConflict());
    mockMvc
        .perform(
            patch(configurationPath)
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, archived.getResponse().getHeader(HttpHeaders.ETAG))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"state\":\"ACTIVE\",\"enabled\":false}"))
        .andExpect(status().isConflict());

    MvcResult cancelledBooking =
        mockMvc
            .perform(get("/api/v2/bookings/" + bookingId).header("apiKey", fixture.userKey()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("CANCELLED"))
            .andReturn();
    mockMvc
        .perform(
            patch("/api/v2/bookings/" + bookingId)
                .header("apiKey", fixture.userKey())
                .header(
                    HttpHeaders.IF_MATCH,
                    cancelledBooking.getResponse().getHeader(HttpHeaders.ETAG))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"state\":\"CANCELLED\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("errors.booking.timeSlotBooking.target.unavailable"));

    MvcResult restored =
        mockMvc
            .perform(
                patch(configurationPath)
                    .header("apiKey", fixture.userKey())
                    .header(
                        HttpHeaders.IF_MATCH, archived.getResponse().getHeader(HttpHeaders.ETAG))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"state\":\"ACTIVE\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("ACTIVE"))
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(header().string(HttpHeaders.ETAG, "\"2\""))
            .andReturn();

    mockMvc
        .perform(
            delete(configurationPath)
                .queryParam("permanent", "true")
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, restored.getResponse().getHeader(HttpHeaders.ETAG)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            delete(configurationPath)
                .queryParam("permanent", "true")
                .header("apiKey", fixture.sysadminKey()))
        .andExpect(status().isPreconditionRequired());
    mockMvc
        .perform(
            delete(configurationPath)
                .queryParam("permanent", "true")
                .header("apiKey", fixture.sysadminKey())
                .header(HttpHeaders.IF_MATCH, "\"99\""))
        .andExpect(status().isPreconditionFailed());
    mockMvc
        .perform(
            delete(configurationPath)
                .queryParam("permanent", "true")
                .header("apiKey", fixture.sysadminKey())
                .header(HttpHeaders.IF_MATCH, restored.getResponse().getHeader(HttpHeaders.ETAG)))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(get(configurationPath).header("apiKey", fixture.sysadminKey()))
        .andExpect(status().isNotFound());
    // Permanent deletion removes the live graph, not the sysadmin's audit entry point.
    mockMvc
        .perform(get(configurationPath + "/audit").header("apiKey", fixture.sysadminKey()))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(configurationPath + "/audit").header("apiKey", fixture.userKey()))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get(configurationPath + "/audit").header("apiKey", fixture.otherUserKey()))
        .andExpect(status().isNotFound());
  }

  private long instrumentVisibleToNonOwner(InventorySharingMode sharingMode) throws Exception {
    enableBookings(fixture);
    User owner = fixture.user();
    User nonOwner = fixture.makeOwnerRoleVisibleTo(fixture.otherUser(), owner);
    long instrumentId = fixture.instrument(owner, fixture.marker());
    transactions.executeWithoutResult(
        ignored -> {
          var instrument = instrumentDao.get(instrumentId);
          instrument.setSharingMode(sharingMode);
          // PI visibility gives read-only access; group sharing also permits Inventory edits.
          assertTrue(inventoryPermissions.canUserReadInventoryRecord(instrument, nonOwner));
          assertEquals(
              sharingMode == InventorySharingMode.OWNER_GROUPS,
              inventoryPermissions.canUserEditInventoryRecord(instrument, nonOwner));
        });
    mockMvc
        .perform(
            get("/api/v2/instruments/" + instrumentId).header("apiKey", fixture.otherUserKey()))
        .andExpect(status().isOk());
    return instrumentId;
  }

  private long instrumentHiddenFromOtherUser() {
    enableBookings(fixture);
    long instrumentId = fixture.instrument(fixture.user(), fixture.marker());
    User nonOwner = fixture.otherUser();
    transactions.executeWithoutResult(
        ignored -> {
          var instrument = instrumentDao.get(instrumentId);
          instrument.setSharingMode(InventorySharingMode.OWNER_ONLY);
          assertFalse(inventoryPermissions.canUserReadInventoryRecord(instrument, nonOwner));
        });
    return instrumentId;
  }

  /** The status line and problem body of a configuration create by the other user. */
  private String createAsOtherUser(String document) throws Exception {
    return response(
        post("/api/v2/booking-configurations")
            .header("apiKey", fixture.otherUserKey())
            .contentType(MediaType.APPLICATION_JSON)
            .content(document),
        "errors.booking.configuration.create");
  }

  /** The status line and problem body of a booking create by the other user. */
  private String bookAsOtherUser(long instrumentId) throws Exception {
    Instant start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    return response(
        post("/api/v2/bookings")
            .header("apiKey", fixture.otherUserKey())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"target":{"relationTo":"instruments","value":%d},"start":"%s","end":"%s"}
                """
                    .formatted(instrumentId, start, start.plus(1, ChronoUnit.HOURS))),
        "errors.booking.timeSlotBooking.create");
  }

  /** Asserts the concealed answer: a 400 with the create code naming only the target. */
  private String response(MockHttpServletRequestBuilder request, String expectedCode)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(request)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(expectedCode))
            .andExpect(jsonPath("$.invalidParams.length()").value(1))
            .andExpect(jsonPath("$.invalidParams[0].name").value("target"))
            .andExpect(jsonPath("$.invalidParams[0].reason").value("invalidValue"))
            .andReturn();
    return result.getResponse().getStatus()
        + " "
        + objectMapper.readTree(result.getResponse().getContentAsByteArray());
  }

  private void assertNoConfiguration(long instrumentId) {
    transactions.executeWithoutResult(
        ignored ->
            assertTrue(
                configurationDao
                    .findByTarget(
                        new BookableTargetReference(BookableTargetType.INSTRUMENT, instrumentId))
                    .isEmpty()));
  }

  private String configurationDocument(long instrumentId) {
    return """
    {"enabled":true,"timezone":"UTC","target":{"relationTo":"instruments","value":%d}}
    """
        .formatted(instrumentId);
  }

  private long createBooking(long instrumentId) throws Exception {
    Instant start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    String body =
        """
        {"target":{"relationTo":"instruments","value":%d},"start":"%s","end":"%s"}
        """
            .formatted(instrumentId, start, start.plus(1, ChronoUnit.HOURS));
    MvcResult result =
        mockMvc
            .perform(
                post("/api/v2/bookings")
                    .header("apiKey", fixture.userKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsByteArray())
        .path("id")
        .longValue();
  }
}
