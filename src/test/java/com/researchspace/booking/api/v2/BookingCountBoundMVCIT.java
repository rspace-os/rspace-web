package com.researchspace.booking.api.v2;

import static com.researchspace.testutils.BookingResourceTestFixtures.bookInstrument;
import static com.researchspace.testutils.BookingResourceTestFixtures.configureBooking;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.model.collection.FilterExpression;
import com.researchspace.model.collection.Operator;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.context.WebApplicationContext;

/**
 * A bounded count stops at {@code max + 1} rows, so each test seeds three matches under a bound of
 * one: an operation that drops the bound while rewriting the request counts all three.
 */
@ApiV2WebIntegrationTest
class BookingCountBoundMVCIT {

  private static final int BOUND = 1;

  private final WebApplicationContext context;
  private ApiV2Fixture fixture;

  @Autowired
  BookingCountBoundMVCIT(WebApplicationContext context) {
    this.context = context;
  }

  @BeforeEach
  void setUp() {
    fixture = ApiV2Fixture.in(context);
  }

  @AfterEach
  void tearDown() {
    fixture.cleanUp();
  }

  @Test
  void bookingCountKeepsTheBoundThroughTheRequesterRewrite() {
    long instrumentId = fixture.instrument(fixture.user(), fixture.marker());
    configureBooking(fixture, instrumentId, "UTC", fixture.userKey());
    Instant start = alignedStart();
    List<Object> bookingIds = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      Instant slot = start.plus(i, ChronoUnit.HOURS);
      bookingIds.add(bookInstrument(fixture, instrumentId, slot, slot.plus(1, ChronoUnit.HOURS)));
    }
    var request =
        ResourceRequest.unpaged(
                new FilterExpression.Comparison("id", Operator.IN, bookingIds, false))
            .withCountMax(BOUND);

    assertEquals(
        BOUND + 1,
        context.getBean(TimeSlotBookingResourceOperations.class).count(request, fixture.user()));
  }

  @Test
  void configurationCountKeepsTheBoundThroughTheLocationRewrite() {
    ApiContainer room = fixture.container(fixture.user(), "room " + fixture.marker());
    for (int i = 0; i < 3; i++) {
      long instrumentId = fixture.instrumentIn(fixture.user(), fixture.marker() + " " + i, room);
      configureBooking(fixture, instrumentId, "UTC", fixture.userKey());
    }
    var request =
        ResourceRequest.unpaged(
                new FilterExpression.Comparison(
                    "location", Operator.EQUAL, List.of(room.getId()), false))
            .withCountMax(BOUND);

    assertEquals(
        BOUND + 1,
        context
            .getBean(BookingConfigurationResourceOperations.class)
            .count(request, fixture.user()));
  }

  private static Instant alignedStart() {
    Instant candidate = Instant.now().plus(7, ChronoUnit.DAYS);
    return Instant.ofEpochSecond(((candidate.getEpochSecond() + 899) / 900) * 900);
  }
}
