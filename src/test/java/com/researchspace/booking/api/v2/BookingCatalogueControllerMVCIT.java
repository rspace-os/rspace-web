package com.researchspace.booking.api.v2;

import static com.researchspace.featureflags.FeatureFlags.BOOKING_ENABLED;
import static com.researchspace.testutils.BookingResourceTestFixtures.bookInstrument;
import static com.researchspace.testutils.BookingResourceTestFixtures.configureBooking;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.model.User;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.UserManager;
import com.researchspace.service.impl.AbstractAppInitializor;
import com.researchspace.service.inventory.InstrumentEntityApiManager;
import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import java.time.Instant;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

@ApiV2WebIntegrationTest
class BookingCatalogueControllerMVCIT {
  private final WebApplicationContext context;
  private final FeatureFlagManager featureFlags;
  private final UserManager userManager;
  private final InstrumentEntityApiManager instrumentManager;

  @Autowired
  BookingCatalogueControllerMVCIT(
      WebApplicationContext context,
      FeatureFlagManager featureFlags,
      UserManager userManager,
      InstrumentEntityApiManager instrumentManager) {
    this.context = context;
    this.featureFlags = featureFlags;
    this.userManager = userManager;
    this.instrumentManager = instrumentManager;
  }

  private ApiV2Fixture fixture;
  private MockMvc mockMvc;
  private boolean originalBookingBaseline;

  @BeforeEach
  void setUp() {
    fixture = ApiV2Fixture.in(context);
    mockMvc = fixture.mockMvc();
    User sysadmin = sysadmin();
    originalBookingBaseline =
        featureFlags.getFeatureFlag(BOOKING_ENABLED, sysadmin).orElseThrow().isBaselineValue();
    setBookingEnabled(true);
  }

  @AfterEach
  void tearDown() {
    fixture.cleanUp();
    setBookingEnabled(originalBookingBaseline);
  }

  @Test
  void currentViewerOwnerPresetFiltersCatalogueAndConfigurations() throws Exception {
    long instrument = fixture.instrument(fixture.user(), fixture.marker());
    long configuration = configureBooking(fixture, instrument, "UTC", fixture.userKey());
    for (String resource : List.of("booking-catalogue", "booking-configurations")) {
      mockMvc
          .perform(
              get("/api/v2/" + resource)
                  .header("apiKey", fixture.userKey())
                  .queryParam("totals", "true")
                  .queryParam("where", "id==" + configuration + ";targetOwner==me"))
          .andExpect(status().isOk())
          .andExpect(
              jsonPath(resource.equals("booking-catalogue") ? "$.total" : "$.totalDocs").value(1));
      for (String invalid : List.of("targetOwner==12", "targetOwner==me,id==0")) {
        mockMvc
            .perform(
                get("/api/v2/" + resource)
                    .header("apiKey", fixture.userKey())
                    .queryParam("where", invalid))
            .andExpect(status().isBadRequest());
      }
    }
  }

  @Test
  void configurationsExcludeDeletedTargetsWithAndWithoutOwnerPreset() throws Exception {
    long instrument = fixture.instrument(fixture.user(), fixture.marker());
    long configuration = configureBooking(fixture, instrument, "UTC", fixture.userKey());
    instrumentManager.markInstrumentAsDeleted(instrument, fixture.user());
    for (String suffix : List.of("", ";targetOwner==me")) {
      mockMvc
          .perform(
              get("/api/v2/booking-configurations")
                  .header("apiKey", fixture.userKey())
                  .queryParam("totals", "true")
                  .queryParam("where", "id==" + configuration + suffix))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalDocs").value(0));
    }
  }

  @Test
  void requiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/v2/booking-catalogue")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/v2/booking-catalogue/locations"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void appliesTheCompleteFilterBeforePaginationAndRejectsInvalidSelectors() throws Exception {
    long instrument = fixture.instrument(fixture.user(), fixture.marker());
    long configuration = configureBooking(fixture, instrument, "UTC", fixture.userKey());
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .header("apiKey", fixture.userKey())
                .queryParam("where", "id==" + configuration + ";id=ge=" + configuration))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1));
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .header("apiKey", fixture.userKey())
                .queryParam("where", "target==IN" + instrument + ";target==IN" + (instrument + 1)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0));
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .header("apiKey", fixture.userKey())
                .queryParam("where", "password==secret"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void discoversConfiguredItemsWithoutEventsAndPagesInTheDatabase() throws Exception {
    long firstInstrument = fixture.instrument(fixture.user(), "Alpha scope " + fixture.marker());
    long secondInstrument = fixture.instrument(fixture.user(), "Beta scope " + fixture.marker());
    configureBooking(fixture, firstInstrument, "UTC", fixture.userKey());
    configureBooking(fixture, secondInstrument, "UTC", fixture.userKey());

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("q", fixture.marker())
                .queryParam("page", "1")
                .queryParam("limit", "1")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].name").value("Alpha scope " + fixture.marker()));

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("q", fixture.marker())
                .queryParam("page", "2")
                .queryParam("limit", "1")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.items[0].name").value("Beta scope " + fixture.marker()));
  }

  @Test
  void searchesByGlobalIdNameDescriptionAndReadableLocation() throws Exception {
    String nameMarker = "CatalogueNameMarker " + fixture.marker();
    String descriptionMarker = "CatalogueDescriptionMarker " + fixture.marker();
    String locationMarker = "CatalogueLocationMarker " + fixture.marker();
    long byName = fixture.instrument(fixture.user(), nameMarker);
    long byDescription =
        fixture.instrument(fixture.user(), "Unrelated instrument", descriptionMarker);
    ApiContainer parent = fixture.container(fixture.user(), locationMarker);
    long byLocation = fixture.instrumentIn(fixture.user(), "Another instrument", parent);
    configureBooking(fixture, byName, "UTC", fixture.userKey());
    configureBooking(fixture, byDescription, "UTC", fixture.userKey());
    configureBooking(fixture, byLocation, "UTC", fixture.userKey());

    assertCatalogueSearch(nameMarker, "IN" + byName);
    assertCatalogueSearch(descriptionMarker, "IN" + byDescription);
    assertCatalogueSearch(locationMarker, "IN" + byLocation);
    assertCatalogueSearch("IN" + byDescription, "IN" + byDescription);
  }

  @Test
  void oversizedLocationPageReturnsNoOptionsAndKeepsTheTotal() throws Exception {
    ApiContainer parent = fixture.container(fixture.user(), "Paging lab " + fixture.marker());
    long instrument = fixture.instrumentIn(fixture.user(), fixture.marker(), parent);
    configureBooking(fixture, instrument, "UTC", fixture.userKey());

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue/locations")
                .queryParam("q", fixture.marker())
                .queryParam("page", Integer.toString(Integer.MAX_VALUE))
                .queryParam("limit", "100")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void filtersByExactReadableImmediateParentAndPagesLocationOptions() throws Exception {
    ApiContainer parent = fixture.container(fixture.user(), "Imaging lab " + fixture.marker());
    String parentGlobalId = "IC" + parent.getId();
    long inParent = fixture.instrumentIn(fixture.user(), "Confocal " + fixture.marker(), parent);
    long outside = fixture.instrument(fixture.user(), "Centrifuge " + fixture.marker());
    configureBooking(fixture, inParent, "UTC", fixture.userKey());
    configureBooking(fixture, outside, "UTC", fixture.userKey());

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("location", parentGlobalId)
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].globalId").value("IN" + inParent))
        .andExpect(jsonPath("$.items[0].location.globalId").value(parentGlobalId));

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue/locations")
                .queryParam("q", "Imaging lab")
                .queryParam("limit", "1")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].globalId").value(parentGlobalId));

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("location", "IC999999999")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.items").isEmpty());

    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("location", "BE" + parent.getId())
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.items").isEmpty());
  }

  @Test
  void filtersAndCountsAvailabilityOnTheServer() throws Exception {
    long free = fixture.instrument(fixture.user(), "Free scope " + fixture.marker());
    long booked = fixture.instrument(fixture.user(), "Booked scope " + fixture.marker());
    configureBooking(fixture, free, "UTC", fixture.userKey());
    configureBooking(fixture, booked, "UTC", fixture.userKey());
    Instant tomorrow = Instant.parse("2099-01-02T10:00:00Z");
    bookInstrument(fixture, free, tomorrow, tomorrow.plusSeconds(3600));
    Instant ten = Instant.parse("2099-01-01T10:00:00Z");
    bookInstrument(fixture, booked, ten, ten.plusSeconds(3600));

    for (String[] expected :
        List.of(
            new String[] {"available-now", "IN" + free},
            new String[] {"free-later-today", "IN" + booked})) {
      mockMvc
          .perform(
              availabilityWindow(get("/api/v2/booking-catalogue"))
                  .queryParam("q", fixture.marker())
                  .queryParam("availability", expected[0])
                  .header("apiKey", fixture.userKey()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.total").value(1))
          .andExpect(jsonPath("$.items.length()").value(1))
          .andExpect(jsonPath("$.items[0].globalId").value(expected[1]));
    }

    mockMvc
        .perform(
            availabilityWindow(get("/api/v2/booking-catalogue/availability-counts"))
                .queryParam("q", fixture.marker())
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.availableNow").value(1))
        .andExpect(jsonPath("$.freeLaterToday").value(1));
    mockMvc
        .perform(
            availabilityWindow(get("/api/v2/booking-catalogue/availability-counts"))
                .queryParam("q", fixture.marker())
                .header("apiKey", fixture.otherUserKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.availableNow").value(0))
        .andExpect(jsonPath("$.freeLaterToday").value(0));
  }

  @Test
  void rejectsAnUnknownAvailabilityOrAMissingWindow() throws Exception {
    mockMvc
        .perform(
            availabilityWindow(get("/api/v2/booking-catalogue"))
                .queryParam("availability", "free-soon")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("errors.api.v2.bookingCatalogue.availability.invalid"));
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("availability", "available-now")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue/availability-counts")
                .queryParam("start", "2099-01-02T00:00:00Z")
                .queryParam("end", "2099-01-01T00:00:00Z")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isBadRequest());
  }

  /**
   * A principal investigator reads a member's owner-only item through role visibility alone. When
   * that item sits in a third person's Container the investigator cannot read, the item has no
   * readable location, while its owner reads the same Container through the item. Every location
   * operator must agree between its correlated SQL form (a top-level rule) and its listed form
   * (inside a disjunction), on the catalogue, the Calendar events and the Calendar resources.
   */
  @Test
  void locationFiltersFollowTheReadableParentRuleWithoutListingItems() throws Exception {
    User owner = fixture.user();
    User containerOwner = fixture.makeOwnerRoleVisibleTo(fixture.otherUser(), owner);
    fixture.makeOwnerRoleVisibleTo(fixture.thirdUser(), owner);
    owner = userManager.get(owner.getId());
    ApiContainer foreign = fixture.container(containerOwner, "Shared bench " + fixture.marker());
    ApiContainer own = fixture.container(owner, "Own bench " + fixture.marker());
    long hidden = fixture.instrumentIn(owner, "Hidden parent " + fixture.marker(), foreign);
    ApiInstrument ownerOnly = new ApiInstrument();
    ownerOnly.setId(hidden);
    ownerOnly.setSharingMode(ApiInventoryRecordInfo.ApiInventorySharingMode.OWNER_ONLY);
    instrumentManager.updateApiInstrument(ownerOnly, owner);
    long visible = fixture.instrumentIn(owner, "Visible parent " + fixture.marker(), own);
    configureBooking(fixture, hidden, "UTC", fixture.userKey());
    configureBooking(fixture, visible, "UTC", fixture.userKey());
    Instant morning = Instant.parse("2099-05-05T09:00:00Z");
    bookInstrument(fixture, hidden, morning, morning.plusSeconds(3600));
    bookInstrument(fixture, visible, morning.plusSeconds(7200), morning.plusSeconds(10800));
    String foreignId = "IC" + foreign.getId();
    String ownId = "IC" + own.getId();

    // Filter, then the matching items for the owner and for the investigator.
    Object[][] cases = {
      {"location=exists=true", List.of(hidden, visible), List.of(visible)},
      {"location=exists=false", List.of(), List.of(hidden)},
      {"location==" + foreignId, List.of(hidden), List.of()},
      {"location!=" + foreignId, List.of(visible), List.of(hidden, visible)},
      {"location=in=(" + foreignId + "," + ownId + ")", List.of(hidden, visible), List.of(visible)},
      {"location=out=(" + ownId + ")", List.of(hidden), List.of(hidden)},
    };
    for (Object[] expected : cases) {
      for (String where : List.of((String) expected[0], expected[0] + ",id==0")) {
        assertLocationFilter(where, fixture.userKey(), (List<?>) expected[1]);
        assertLocationFilter(where, fixture.thirdUserKey(), (List<?>) expected[2]);
      }
    }
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("q", fixture.marker())
                .queryParam("where", "location=exists=false")
                .header("apiKey", fixture.thirdUserKey()))
        .andExpect(jsonPath("$.items[0].location").isEmpty());
  }

  private void assertLocationFilter(String where, String apiKey, List<?> items) throws Exception {
    String reason = where + " for " + (apiKey.equals(fixture.userKey()) ? "owner" : "investigator");
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("q", fixture.marker())
                .queryParam("where", where)
                .header("apiKey", apiKey))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total", Matchers.describedAs(reason, Matchers.is(items.size()))));
    mockMvc
        .perform(
            get("/api/v2/booking-calendar/events")
                .queryParam("start", "2099-05-05T00:00:00Z")
                .queryParam("end", "2099-05-06T00:00:00Z")
                .queryParam("q", fixture.marker())
                .queryParam("where", where)
                .header("apiKey", apiKey))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                "$.totalDocs",
                Matchers.describedAs("events " + reason, Matchers.is(items.size()))));
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue/calendar")
                .queryParam("start", "2099-05-05T00:00:00Z")
                .queryParam("end", "2099-05-06T00:00:00Z")
                .queryParam("q", fixture.marker())
                .queryParam("eventWhere", where)
                .header("apiKey", apiKey))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                "$.total", Matchers.describedAs("resources " + reason, Matchers.is(items.size()))));
  }

  private static MockHttpServletRequestBuilder availabilityWindow(
      MockHttpServletRequestBuilder request) {
    return request
        .queryParam("start", "2099-01-01T00:00:00Z")
        .queryParam("end", "2099-01-02T00:00:00Z")
        .queryParam("now", "2099-01-01T10:30:00Z");
  }

  @Test
  void unsupportedTypeDoesNotAdvertiseInstrumentFacet() throws Exception {
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("type", "NOTATYPE")
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.facets.types").isEmpty());
  }

  @Test
  void noMatchDoesNotAdvertiseInstrumentFacet() throws Exception {
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("q", "no catalogue item has this marker " + fixture.marker())
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.facets.types").isEmpty());
  }

  @Test
  void catalogueIsHiddenWhenBookingIsDisabled() throws Exception {
    setBookingEnabled(false);

    mockMvc
        .perform(get("/api/v2/booking-catalogue").header("apiKey", fixture.userKey()))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/v2/booking-catalogue/locations").header("apiKey", fixture.userKey()))
        .andExpect(status().isNotFound());

    setBookingEnabled(true);
  }

  private User sysadmin() {
    return userManager.getUserByUsername(AbstractAppInitializor.SYSADMIN_UNAME);
  }

  private void assertCatalogueSearch(String query, String expectedGlobalId) throws Exception {
    mockMvc
        .perform(
            get("/api/v2/booking-catalogue")
                .queryParam("q", query)
                .header("apiKey", fixture.userKey()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].globalId").value(expectedGlobalId));
  }

  private void setBookingEnabled(boolean enabled) {
    User sysadmin = sysadmin();
    featureFlags
        .updateFeatureFlag(
            BOOKING_ENABLED, new FeatureFlagManager.Patch(enabled, false, null), sysadmin, sysadmin)
        .orElseThrow();
  }
}
