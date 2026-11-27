package com.researchspace.booking.api.v2;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.api.v2.model.ApiV2FieldsetQuery;
import com.researchspace.api.v2.model.ApiV2ListResult;
import com.researchspace.api.v2.query.ApiV2ResourceRequestParser;
import com.researchspace.api.v2.resource.ApiV2ResourceCatalog;
import com.researchspace.api.v2.resource.ApiV2ResourceException;
import com.researchspace.api.v2.resource.ApiV2ResourceRegistration;
import com.researchspace.booking.config.BookingResourceAccessConfiguration;
import com.researchspace.booking.service.BookingCalendarSearchManager;
import com.researchspace.booking.service.BookingCatalogueManager;
import com.researchspace.inventory.model.ApiV2InstrumentResource;
import com.researchspace.model.booking.ApiV2TimeSlotBookingResource;
import com.researchspace.model.booking.BookingPrivacy;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.collection.CollectionDescription;
import com.researchspace.model.collection.IncludeTree;
import com.researchspace.model.collection.ResourcePage;
import com.researchspace.model.collection.ResourceRenderer;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.model.collection.RuntimeFieldSelection;
import com.researchspace.model.collection.Sort;
import com.researchspace.service.FeatureFlagManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Calendar-specific queries with one server-owned scope for event and resource paging. */
@RestController
@RequestMapping("/api/v2")
@Tag(
    name = "booking-calendar",
    description = "Calendar event searches and availability views.",
    extensions =
        @Extension(properties = @ExtensionProperty(name = "x-tag-group", value = "Booking")))
@Tag(
    name = "booking-catalogue",
    description = "The catalogue of bookable resources and their availability.",
    extensions =
        @Extension(properties = @ExtensionProperty(name = "x-tag-group", value = "Booking")))
public class BookingCalendarController {

  /**
   * A page of calendar events. The total is always counted, so {@code totalDocs} is always present.
   */
  @Schema(name = "BookingCalendarEventsPage")
  public record CalendarEventsPage(
      @ArraySchema(schema = @Schema(ref = "#/components/schemas/BookingsRead"))
          List<Map<String, Object>> docs,
      int page,
      int limit,
      boolean hasNextPage,
      long totalDocs,
      boolean totalIsLowerBound) {
    static CalendarEventsPage of(ApiV2ListResult<Map<String, Object>> result) {
      return new CalendarEventsPage(
          result.docs(),
          result.page(),
          result.limit(),
          result.hasNextPage(),
          result.totalDocs(),
          Boolean.TRUE.equals(result.totalIsLowerBound()));
    }
  }

  private final BookingCatalogueManager catalogue;
  private final BookingCalendarSearchManager calendar;
  private final ApiV2ResourceCatalog resources;
  private final CollectionDescription<TimeSlotBooking> description;
  private final CollectionDescription<TimeSlotBooking> filterDescription;
  private final FeatureFlagManager featureFlags;

  public BookingCalendarController(
      BookingCatalogueManager catalogue,
      BookingCalendarSearchManager calendar,
      ApiV2ResourceCatalog resources,
      FeatureFlagManager featureFlags,
      @Qualifier(BookingResourceAccessConfiguration.TIME_SLOT_BOOKING_DESCRIPTION)
          CollectionDescription<TimeSlotBooking> description) {
    this.catalogue = catalogue;
    this.calendar = calendar;
    this.resources = resources;
    this.featureFlags = featureFlags;
    this.description = description;
    this.filterDescription =
        ApiV2TimeSlotBookingResource.calendarFilterDescription(
            description.accessPolicy().readAccess());
  }

  @GetMapping("/booking-catalogue/calendar")
  @Operation(
      operationId = "searchCalendarCatalogue",
      summary = "Search bookable instruments in a calendar interval",
      tags = "booking-calendar",
      responses = {
        @ApiResponse(responseCode = "200", description = "Matching calendar results."),
        @ApiResponse(responseCode = "400"),
        @ApiResponse(responseCode = "401"),
        @ApiResponse(responseCode = "404", description = "Booking is unavailable."),
        @ApiResponse(responseCode = "429"),
        @ApiResponse(responseCode = "500")
      })
  public BookingCatalogueManager.Page items(
      @Parameter(description = "Inclusive interval start.") @RequestParam Instant start,
      @Parameter(description = "Exclusive interval end.") @RequestParam Instant end,
      @Parameter(
              description =
                  "RSQL item filters, including targetOwner==me (equality only, outside OR groups)."
                      + " The effective subject is resolved on every request.")
          @RequestParam(required = false)
          String where,
      @Parameter(
              description =
                  "RSQL event filters, including requester.value==me and targetOwner==me. Owner"
                      + " comparisons must be outside OR groups.")
          @RequestParam(required = false)
          String eventWhere,
      @RequestParam(required = false) @Size(max = 255) String q,
      @RequestParam(defaultValue = "false") boolean mine,
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    BookingControllerSupport.requireEnabled(featureFlags, caller.subject());
    validateInterval(start, end);
    return catalogue.searchCalendar(
        q,
        filtered("booking-configurations", where, new ApiV2FieldsetQuery(), caller),
        filteredCalendarEvents(eventWhere, new ApiV2FieldsetQuery(), caller),
        start,
        end,
        mine,
        page,
        limit,
        caller.subject());
  }

  @GetMapping("/booking-calendar/events")
  @Operation(
      operationId = "searchCalendarEvents",
      summary = "Search visible calendar events",
      tags = "booking-calendar",
      responses = {
        @ApiResponse(responseCode = "200", description = "Matching calendar results."),
        @ApiResponse(responseCode = "400"),
        @ApiResponse(responseCode = "401"),
        @ApiResponse(responseCode = "404", description = "Booking is unavailable."),
        @ApiResponse(responseCode = "429"),
        @ApiResponse(responseCode = "500")
      })
  public CalendarEventsPage events(
      @Parameter(description = "Inclusive interval start.") @RequestParam Instant start,
      @Parameter(description = "Exclusive interval end.") @RequestParam Instant end,
      @Parameter(
              description =
                  "RSQL event filters, including requester.value==me and targetOwner==me. Owner"
                      + " equality is allowed only outside OR groups. The effective subject is"
                      + " resolved on every request.")
          @RequestParam(required = false)
          String where,
      @RequestParam(required = false) @Size(max = 255) String q,
      @RequestParam(defaultValue = "false") boolean mine,
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "100") @Min(1) @Max(100) int limit,
      @ModelAttribute("fieldsets") ApiV2FieldsetQuery fieldsets,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    BookingControllerSupport.requireEnabled(featureFlags, caller.subject());
    validateInterval(start, end);
    var registration = resources.find("bookings").orElseThrow();
    ResourceRequest parsed = filteredCalendarEvents(where, fieldsets, caller, registration);
    ResourceRequest request =
        new ResourceRequest(
            parsed.filter(),
            parsed.serverConstraint(),
            List.of(new Sort("start", true), new Sort("id", true)),
            new ResourceRequest.Page(page, limit),
            parsed.fieldSelections(),
            IncludeTree.toDepth(description, resources.registry(), 1),
            parsed.runtime());
    ResourcePage<TimeSlotBooking> result =
        calendar.events(request, start, end, q, mine, caller.subject());
    Set<Object> targetIds =
        result.resources().stream()
            .map(TimeSlotBooking::getVisibleTarget)
            .filter(Objects::nonNull)
            .map(target -> (Object) target.id())
            .collect(Collectors.toSet());
    var targets =
        resources
            .find(ApiV2InstrumentResource.RESOURCE_NAME)
            .orElseThrow()
            .resolveReadable(targetIds, caller.subject());
    Set<Object> requesterIds =
        result.resources().stream()
            .filter(booking -> booking.getPrivacy() == BookingPrivacy.FULL)
            .map(TimeSlotBooking::getRequester)
            .filter(Objects::nonNull)
            .map(requester -> (Object) requester.getId())
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    var requesters =
        resources.find("users").orElseThrow().resolveReadable(requesterIds, caller.subject());
    List<Map<String, Object>> documents =
        new ResourceRenderer(resources.registry())
            .renderAll(
                result.resources(),
                description,
                ignored -> request.fields(),
                request.fieldSelections(),
                request.includes(),
                (name, id) ->
                    switch (name) {
                      case ApiV2InstrumentResource.RESOURCE_NAME ->
                          Optional.ofNullable(targets.get(id));
                      case "users" -> Optional.ofNullable(requesters.get(id));
                      default -> Optional.empty();
                    });
    registration.decorateRuntimeValues(request, caller.subject(), result.resources(), documents);
    return CalendarEventsPage.of(
        ApiV2ListResult.counted(documents, result.total(), page, limit, true, null));
  }

  private ResourceRequest filtered(
      String resource, String where, ApiV2FieldsetQuery fieldsets, ApiV2Caller caller) {
    var registration = resources.find(resource).orElseThrow();
    return ApiV2ResourceRequestParser.filtered(
        where,
        fieldsets,
        registration.description(),
        resources.registry(),
        registration.runtimeFieldContext(caller.subject()));
  }

  private ResourceRequest filteredCalendarEvents(
      String where, ApiV2FieldsetQuery fieldsets, ApiV2Caller caller) {
    var registration = resources.find("bookings").orElseThrow();
    return filteredCalendarEvents(where, fieldsets, caller, registration);
  }

  private ResourceRequest filteredCalendarEvents(
      String where,
      ApiV2FieldsetQuery fieldsets,
      ApiV2Caller caller,
      ApiV2ResourceRegistration<?, ?> registration) {
    var runtime = registration.runtimeFieldContext(caller.subject());
    ResourceRequest filter =
        ApiV2ResourceRequestParser.filtered(
            where, filterDescription, resources.registry(), runtime);
    ResourceRequest projection =
        ApiV2ResourceRequestParser.filtered(
            null, fieldsets, description, resources.registry(), runtime);
    return new ResourceRequest(
        filter.filter(),
        List.of(),
        new ResourceRequest.Page(1, 1),
        projection.fieldSelections(),
        IncludeTree.empty(),
        mergeRuntime(filter.runtime(), projection.runtime()));
  }

  private static RuntimeFieldSelection mergeRuntime(
      RuntimeFieldSelection filter, RuntimeFieldSelection projection) {
    var selectors = new LinkedHashMap<>(filter.selectors());
    selectors.putAll(projection.selectors());
    var throughRelationship = new LinkedHashMap<>(filter.throughRelationship());
    throughRelationship.putAll(projection.throughRelationship());
    return new RuntimeFieldSelection(selectors, projection.projected(), throughRelationship);
  }

  private static void validateInterval(Instant start, Instant end) {
    if (!start.isBefore(end))
      throw ApiV2ResourceException.badRequest("errors.booking.timeSlotBooking.window");
  }
}
