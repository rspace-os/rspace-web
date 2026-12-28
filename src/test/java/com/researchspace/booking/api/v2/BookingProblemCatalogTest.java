package com.researchspace.booking.api.v2;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v2.controller.ProblemCatalogTitleCheck;
import org.junit.jupiter.api.Test;

class BookingProblemCatalogTest {

  @Test
  void everyParameterizedBookingProblemMessageHasAStableSiblingTitle() throws Exception {
    int checked =
        ProblemCatalogTitleCheck.assertSiblingTitles(key -> key.startsWith("errors.booking."));
    // Booking problem messages with arguments exist, so an empty check means the keys moved.
    assertTrue(checked > 0);
  }
}
