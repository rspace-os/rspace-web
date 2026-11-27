package com.researchspace.booking.api.v2;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.api.v2.query.ApiV2ResourceRequestParser;
import com.researchspace.api.v2.resource.ApiV2ResourceCatalog;
import com.researchspace.api.v2.resource.ApiV2ResourceException;
import com.researchspace.api.v2.resource.ApiV2ResourceRegistration;
import com.researchspace.booking.service.BookingCatalogueManager;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.service.FeatureFlagManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Dedicated resource-discovery transport for Booking. */
@RestController
@RequestMapping("/api/v2/booking-catalogue")
@Tag(
    name = "booking-catalogue",
    description = "The catalogue of bookable resources and their availability.",
    extensions =
        @Extension(properties = @ExtensionProperty(name = "x-tag-group", value = "Booking")))
public class BookingCatalogueController {

  private static final Duration MAX_AVAILABILITY_WINDOW = Duration.ofDays(2);

  private final BookingCatalogueManager manager;
  private final ApiV2ResourceCatalog resources;
  private final FeatureFlagManager featureFlags;

  public BookingCatalogueController(
      BookingCatalogueManager manager,
      ApiV2ResourceCatalog resources,
      FeatureFlagManager featureFlags) {
    this.manager = manager;
    this.resources = resources;
    this.featureFlags = featureFlags;
  }

  @GetMapping
  @Operation(
      operationId = "searchBookingCatalogue",
      summary = "Search the Booking catalogue",
      tags = "booking-catalogue",
      responses = {
        @ApiResponse(responseCode = "200", description = "Matching bookable instruments."),
        @ApiResponse(responseCode = "400"),
        @ApiResponse(responseCode = "401"),
        @ApiResponse(responseCode = "404", description = "Booking is unavailable."),
        @ApiResponse(responseCode = "429"),
        @ApiResponse(responseCode = "500")
      })
  public BookingCatalogueManager.Page search(
      @RequestParam(name = "q", required = false) @Size(max = 255) String query,
      @RequestParam(required = false) String target,
      @Parameter(
              description =
                  "RSQL item filters, including targetOwner==me (equality only, outside OR groups)."
                      + " The effective subject is resolved on every request.")
          @RequestParam(required = false)
          String where,
      @RequestParam(name = "type", required = false) List<String> targetTypes,
      @RequestParam(name = "location", required = false) List<String> locations,
      @RequestParam(required = false) BookingCatalogueManager.Capability capability,
      @RequestParam(defaultValue = "false") boolean mine,
      @Parameter(schema = @Schema(allowableValues = {"available-now", "free-later-today"}))
          @RequestParam(required = false)
          String availability,
      @Parameter(description = "Inclusive interval start.") @RequestParam(required = false)
          Instant start,
      @Parameter(description = "Exclusive interval end.") @RequestParam(required = false)
          Instant end,
      @RequestParam(required = false) Instant now,
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    BookingControllerSupport.requireEnabled(featureFlags, caller.subject());
    BookingCatalogueManager.Availability category =
        availability == null
            ? null
            : BookingCatalogueManager.Availability.fromValue(availability)
                .orElseThrow(BookingCatalogueController::invalidAvailability);
    BookingCatalogueManager.AvailabilityWindow window =
        category == null ? null : window(start, end, now);
    return manager.search(
        query,
        target,
        filtered(where, caller),
        targetTypes == null ? List.of() : targetTypes,
        locations == null ? List.of() : locations,
        capability,
        mine,
        category,
        window,
        page,
        limit,
        caller.subject());
  }

  /**
   * Counts the items in each availability quick filter under the same filters as {@link #search},
   * so a client needs no rows to label the filters.
   */
  @GetMapping("/availability-counts")
  @Operation(
      operationId = "countBookingCatalogueAvailability",
      summary = "Count bookable items by current availability")
  public BookingCatalogueManager.AvailabilityCounts countAvailability(
      @RequestParam(name = "q", required = false) @Size(max = 255) String query,
      @RequestParam(required = false) String target,
      @Parameter(
              description =
                  "RSQL item filters, including targetOwner==me (equality only, outside OR groups)."
                      + " The effective subject is resolved on every request.")
          @RequestParam(required = false)
          String where,
      @RequestParam(name = "type", required = false) List<String> targetTypes,
      @RequestParam(name = "location", required = false) List<String> locations,
      @RequestParam(required = false) BookingCatalogueManager.Capability capability,
      @RequestParam(defaultValue = "false") boolean mine,
      @Parameter(description = "Inclusive interval start.") @RequestParam(required = false)
          Instant start,
      @Parameter(description = "Exclusive interval end.") @RequestParam(required = false)
          Instant end,
      @RequestParam(required = false) Instant now,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    BookingControllerSupport.requireEnabled(featureFlags, caller.subject());
    return manager.countAvailability(
        query,
        target,
        filtered(where, caller),
        targetTypes == null ? List.of() : targetTypes,
        locations == null ? List.of() : locations,
        capability,
        mine,
        window(start, end, now),
        caller.subject());
  }

  @GetMapping("/locations")
  @Operation(
      operationId = "searchBookingCatalogueLocations",
      summary = "Search Booking catalogue locations",
      tags = "booking-catalogue",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "Locations containing bookable instruments."),
        @ApiResponse(responseCode = "400"),
        @ApiResponse(responseCode = "401"),
        @ApiResponse(responseCode = "404", description = "Booking is unavailable."),
        @ApiResponse(responseCode = "429"),
        @ApiResponse(responseCode = "500")
      })
  public BookingCatalogueManager.LocationPage searchLocations(
      @RequestParam(name = "q", required = false) @Size(max = 255) String query,
      @RequestParam(name = "type", required = false) List<String> targetTypes,
      @RequestParam(name = "globalId", required = false) @Size(max = 100) List<String> globalIds,
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    BookingControllerSupport.requireEnabled(featureFlags, caller.subject());
    return manager.searchLocations(
        query,
        targetTypes == null ? List.of() : targetTypes,
        globalIds == null ? List.of() : globalIds,
        page,
        limit,
        caller.subject());
  }

  private ResourceRequest filtered(String where, ApiV2Caller caller) {
    ApiV2ResourceRegistration<?, ?> registration =
        resources.find("booking-configurations").orElseThrow();
    return ApiV2ResourceRequestParser.filtered(
        where,
        registration.description(),
        resources.registry(),
        registration.runtimeFieldContext(caller.subject()));
  }

  /**
   * The caller's availability window. At most two days long, which covers a display day across a
   * daylight-saving change; {@code now} defaults to the server clock.
   */
  private static BookingCatalogueManager.AvailabilityWindow window(
      Instant start, Instant end, Instant now) {
    if (start == null
        || end == null
        || end.isBefore(start)
        || Duration.between(start, end).compareTo(MAX_AVAILABILITY_WINDOW) > 0) {
      throw invalidAvailability();
    }
    return new BookingCatalogueManager.AvailabilityWindow(
        start, end, now == null ? Instant.now() : now);
  }

  private static ApiV2ResourceException invalidAvailability() {
    return ApiV2ResourceException.badRequest("errors.api.v2.bookingCatalogue.availability.invalid");
  }
}
