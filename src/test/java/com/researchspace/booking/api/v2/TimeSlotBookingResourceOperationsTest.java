package com.researchspace.booking.api.v2;

import static com.researchspace.testutils.BookingResourceTestFixtures.translate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.api.v2.model.ApiV2AuditEvent;
import com.researchspace.api.v2.model.ApiV2AuditQuery;
import com.researchspace.api.v2.model.ApiV2AuditResult;
import com.researchspace.api.v2.resource.ApiV2AuditLog;
import com.researchspace.api.v2.resource.ApiV2AuditStrictSearch;
import com.researchspace.api.v2.resource.ApiV2ResourceCatalog;
import com.researchspace.api.v2.resource.ApiV2ResourceException;
import com.researchspace.api.v2.resource.ApiV2ResourceRegistration;
import com.researchspace.api.v2.resource.ApiV2ResourceSpec;
import com.researchspace.api.v2.resource.ResourceOperation;
import com.researchspace.api.v2.resource.ResourceOperations;
import com.researchspace.booking.service.BookingBufferConflictException;
import com.researchspace.booking.service.BookingCancellationReasonLengthException;
import com.researchspace.booking.service.BookingCancellationReasonRequiresCancelException;
import com.researchspace.booking.service.BookingConcurrentModificationException;
import com.researchspace.booking.service.BookingCreateExecutor;
import com.researchspace.booking.service.BookingLocationFilterManager;
import com.researchspace.booking.service.BookingOverlapException;
import com.researchspace.booking.service.ConflictingEvent;
import com.researchspace.booking.service.TimeSlotBookingManager;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.featureflags.FeatureFlags;
import com.researchspace.inventory.model.ApiV2ContainerResource;
import com.researchspace.inventory.model.ApiV2InstrumentResource;
import com.researchspace.model.User;
import com.researchspace.model.booking.ApiV2TimeSlotBookingResource;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingEventKind;
import com.researchspace.model.booking.BookingRequesterFilters;
import com.researchspace.model.booking.BookingState;
import com.researchspace.model.booking.ResolvedBookableTarget;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.collection.ApiV2UserResource;
import com.researchspace.model.collection.CollectionDescription;
import com.researchspace.model.collection.FieldSelection;
import com.researchspace.model.collection.FilterExpression;
import com.researchspace.model.collection.IncludeTree;
import com.researchspace.model.collection.Operator;
import com.researchspace.model.collection.ParsedDocument;
import com.researchspace.model.collection.ResolvedResourceReference;
import com.researchspace.model.collection.ResourcePage;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.model.collection.WriteOperation;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import com.researchspace.service.audit.search.AuditTrailActorVisibility;
import com.researchspace.testutils.BookingResourceTestFixtures;
import com.researchspace.testutils.TestFactory;
import jakarta.ws.rs.NotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class TimeSlotBookingResourceOperationsTest {

  private final TimeSlotBookingManager manager = mock(TimeSlotBookingManager.class);
  private final FeatureFlagManager featureFlags = mock(FeatureFlagManager.class);
  private final BookingCreateExecutor creates = mock(BookingCreateExecutor.class);
  private final TimeSlotBookingResourceOperations operations =
      new TimeSlotBookingResourceOperations(
          manager,
          featureFlags,
          ApiV2TimeSlotBookingResource.DESCRIPTION,
          mock(MessageSourceUtils.class),
          mock(BookingLocationFilterManager.class, invocation -> invocation.getArgument(0)),
          creates);
  private final User actor = mock(User.class);

  @BeforeEach
  void enableBooking() {
    when(featureFlags.isFeatureFlagEnabled(FeatureFlags.BOOKING_ENABLED, actor)).thenReturn(true);
  }

  @Test
  void exposesOnlyTheFirstSliceOperations() {
    ApiV2ResourceSpec<TimeSlotBooking, Long> spec = operations.timeSlotBookingApiV2Resource();

    assertEquals(
        EnumSet.of(
            ResourceOperation.LIST,
            ResourceOperation.COUNT,
            ResourceOperation.READ,
            ResourceOperation.CREATE,
            ResourceOperation.UPDATE),
        spec.exposedOperations());
  }

  @Test
  void limitsRequesterFiltersToEventsWhoseRequesterTheSubjectMaySee() {
    when(actor.getId()).thenReturn(7L);
    ResourceRequest request =
        new ResourceRequest(
            new FilterExpression.Comparison("requester.value", Operator.EQUAL, List.of(42L), false),
            List.of(),
            new ResourceRequest.Page(1, 20),
            FieldSelection.all(),
            IncludeTree.empty());
    var guarded = BookingRequesterFilters.visibleRequestersOnly(request.filter(), 7L);
    when(manager.getBookings(any(ResourceRequest.class), eq(actor)))
        .thenReturn(new ResourcePage<>(List.of(), 0));
    when(manager.countBookings(any(ResourceRequest.class), eq(actor))).thenReturn(0L);

    operations.find(request, actor);
    operations.count(request, actor);

    var captured = ArgumentCaptor.forClass(ResourceRequest.class);
    verify(manager).getBookings(captured.capture(), eq(actor));
    assertEquals(guarded, captured.getValue().filter());
    verify(manager).countBookings(captured.capture(), eq(actor));
    assertEquals(guarded, captured.getValue().filter());
  }

  @Test
  void mapsSchedulingConflictsForBothCreateAndUpdate() {
    var spec = operations.timeSlotBookingApiV2Resource();
    BookingConcurrentModificationException conflict = new BookingConcurrentModificationException();
    Map.of(
            ResourceOperation.CREATE, HttpStatus.CONFLICT,
            ResourceOperation.UPDATE, HttpStatus.PRECONDITION_FAILED)
        .forEach(
            (operation, status) -> {
              var mapping =
                  spec.errorMappings().get(operation).stream()
                      .filter(
                          error ->
                              error.exceptionType() == BookingConcurrentModificationException.class)
                      .findFirst()
                      .orElseThrow();
              assertEquals(status, mapping.translate(conflict).status());
            });
  }

  @Test
  void overlapAndBufferConflictsCarryOnlyTheBlockingEventsPublicInterval() {
    var spec = operations.timeSlotBookingApiV2Resource();
    ConflictingEvent blocking =
        new ConflictingEvent(
            59L,
            BookingEventKind.MAINTENANCE,
            Instant.parse("2026-09-28T08:00:00Z"),
            Instant.parse("2026-09-28T10:00:00Z"));
    BookingProblem.BookingConflict expected =
        new BookingProblem.BookingConflict(
            59L, "MAINTENANCE", "2026-09-28T08:00:00Z", "2026-09-28T10:00:00Z");
    for (ResourceOperation operation :
        EnumSet.of(ResourceOperation.CREATE, ResourceOperation.UPDATE)) {
      ApiV2ResourceException overlap =
          translate(spec, operation, new BookingOverlapException(blocking));
      assertEquals(HttpStatus.CONFLICT, overlap.status());
      assertEquals("errors.booking.timeSlotBooking.overlap", overlap.errorCode());
      assertEquals(BookingProblem.bookingConflict(expected), overlap.extensions());

      ApiV2ResourceException buffer =
          translate(spec, operation, new BookingBufferConflictException(blocking, 15, 30));
      assertEquals(HttpStatus.CONFLICT, buffer.status());
      assertEquals("errors.booking.timeSlotBooking.buffer", buffer.errorCode());
      assertEquals(BookingProblem.bookingBuffer(expected, 15, 30), buffer.extensions());
    }
  }

  @Test
  void translatesCreateAndPresenceAwarePatchCommands() {
    ResolvedResourceReference<BookableTargetType, Long> target =
        BookingResourceTestFixtures.resolved(12L);
    ParsedDocument create =
        new ParsedDocument(
            WriteOperation.CREATE,
            Map.of(
                "target",
                target,
                "start",
                start(),
                "end",
                end(),
                "purpose",
                "Image plate 4",
                "kind",
                BookingEventKind.MAINTENANCE));
    TimeSlotBooking booking = new TimeSlotBooking();
    TimeSlotBookingManager.Create command =
        new TimeSlotBookingManager.Create(
            new ResolvedBookableTarget(
                new BookableTargetReference(BookableTargetType.INSTRUMENT, 12L),
                target.entityAs(Instrument.class)),
            start(),
            end(),
            "Image plate 4",
            BookingEventKind.MAINTENANCE);
    when(manager.createBooking(command, actor, actor)).thenReturn(booking);

    assertEquals(booking, operations.create(create, ApiV2Caller.direct(actor), null).resource());
    verify(manager).createBooking(command, actor, actor);
    when(creates.create(command, "retry-intent", actor, actor))
        .thenReturn(new BookingCreateExecutor.Result(booking, true));
    var replay = operations.create(create, ApiV2Caller.direct(actor), "retry-intent");
    assertEquals(booking, replay.resource());
    assertTrue(replay.replayed());

    ParsedDocument patch = ParsedDocument.update(Map.of("purpose", "", "end", end()));
    operations.update(41L, patch, null, ApiV2Caller.direct(actor));
    verify(manager)
        .updateBooking(
            41L, new TimeSlotBookingManager.Patch(null, end(), true, "", null), actor, actor);
  }

  @Test
  void translatesCancellationReasonAndExposesItsValidationErrors() {
    ParsedDocument patch =
        ParsedDocument.update(
            Map.of(
                "state",
                BookingState.CANCELLED,
                "cancellationReason",
                "Instrument needs recalibration"));
    operations.update(41L, patch, null, ApiV2Caller.direct(actor));
    verify(manager)
        .updateBooking(
            41L,
            new TimeSlotBookingManager.Patch(
                null, null, false, null, BookingState.CANCELLED, "Instrument needs recalibration"),
            actor,
            actor);

    var spec = operations.timeSlotBookingApiV2Resource();
    assertEquals(
        HttpStatus.BAD_REQUEST,
        translate(spec, ResourceOperation.UPDATE, new BookingCancellationReasonLengthException())
            .status());
    assertEquals(
        "errors.booking.timeSlotBooking.cancellationReason.length",
        translate(spec, ResourceOperation.UPDATE, new BookingCancellationReasonLengthException())
            .errorCode());
    assertEquals(
        "errors.booking.timeSlotBooking.cancellationReason.requiresCancel",
        translate(
                spec,
                ResourceOperation.UPDATE,
                new BookingCancellationReasonRequiresCancelException())
            .errorCode());
  }

  @Test
  void auditReadUsesTheOrdinaryLookupAndKeepsCapabilityCheckSeparate() {
    TimeSlotBooking booking = booking(actor);
    when(manager.getBooking(41L, actor)).thenReturn(Optional.of(booking));

    assertEquals(
        Optional.of(booking),
        operations
            .timeSlotBookingApiV2Resource()
            .audit()
            .orElseThrow()
            .findByIdForAudit(41L, actor));
    operations
        .timeSlotBookingApiV2Resource()
        .audit()
        .orElseThrow()
        .requireAuditAccess(booking, actor);

    verify(manager).getBooking(41L, actor);
    verify(manager).requireCanViewAudit(booking, actor);
  }

  @Test
  void featureFlagSuppressesReadsAndRefusesWrites() {
    when(featureFlags.isFeatureFlagEnabled(FeatureFlags.BOOKING_ENABLED, actor)).thenReturn(false);
    ResourceRequest request = ResourceRequest.unpaged(null);

    assertEquals(0, operations.find(request, actor).total());
    assertEquals(0, operations.count(request, actor));
    assertEquals(Optional.empty(), operations.findById(1L, actor));
    assertEquals(
        Optional.empty(),
        operations
            .timeSlotBookingApiV2Resource()
            .audit()
            .orElseThrow()
            .findByIdForAudit(1L, actor));
    assertThrows(
        NotFoundException.class,
        () ->
            operations
                .create(
                    new ParsedDocument(WriteOperation.CREATE, Map.of()),
                    ApiV2Caller.direct(actor),
                    null)
                .resource());
    assertThrows(
        NotFoundException.class,
        () ->
            operations.update(
                1L, ParsedDocument.update(Map.of()), null, ApiV2Caller.direct(actor)));
    verifyNoInteractions(manager);
  }

  /**
   * A bookable item manager with the audit capability often shares no group with the people who
   * book the item, so none of the booking's own events are by users in their directory.
   */
  @Test
  void bookingAuditIncludesEventsByUsersOutsideTheViewersDirectory(@TempDir Path logs)
      throws Exception {
    User itemManager = TestFactory.createAnyUser("item-manager");
    User booker = TestFactory.createAnyUser("outside-booker");
    when(featureFlags.isFeatureFlagEnabled(FeatureFlags.BOOKING_ENABLED, itemManager))
        .thenReturn(true);
    when(manager.getBooking(41L, itemManager)).thenReturn(Optional.of(booking(booker)));
    UserManager users = mock(UserManager.class);
    when(users.getViewableUsers(eq(itemManager), any()))
        .thenReturn(new SearchResultsImpl<User>(List.of(), 0, 0L));
    Instant created = Instant.parse("2026-09-23T12:00:00Z");
    Files.writeString(
        logs.resolve("RSLogs.txt"),
        DateTimeFormatter.ofPattern("dd MMM uuuu HH:mm:ss,SSS", Locale.ENGLISH)
                .withZone(ZoneId.systemDefault())
                .format(created)
            + " - domain:BOOKING action:CREATE [{\"data\":{\"id\":\"bookings:41\","
            + "\"bookingConfigurationId\":\"booking-configurations:12\"}}]"
            + " outside-booker(Outside Booker)\n");
    ApiV2AuditLog auditLog =
        new ApiV2AuditLog(
            new ApiV2AuditStrictSearch(logs.toString(), new AuditTrailActorVisibility(users)),
            Clock.fixed(Instant.parse("2026-09-25T12:00:00Z"), ZoneOffset.UTC),
            100);
    ApiV2ResourceRegistration<?, ?> bookings =
        new ApiV2ResourceCatalog(
                List.of(
                    operations.timeSlotBookingApiV2Resource(),
                    readOnly(ApiV2InstrumentResource.DESCRIPTION),
                    readOnly(ApiV2UserResource.DESCRIPTION),
                    readOnly(ApiV2ContainerResource.DESCRIPTION)))
            .find("bookings")
            .orElseThrow();

    ApiV2AuditResult<ApiV2AuditEvent> page =
        auditLog.search(bookings, "41", new ApiV2AuditQuery(), itemManager);

    assertEquals(1, page.docs().size());
    verify(manager).requireCanViewAudit(any(TimeSlotBooking.class), eq(itemManager));
  }

  @SuppressWarnings("unchecked")
  private static <T> ApiV2ResourceSpec<T, Long> readOnly(CollectionDescription<T> description) {
    return ApiV2ResourceSpec.builder(description, mock(ResourceOperations.class), Long::valueOf)
        .mutationErrors("create-error", "update-error")
        .expose(Set.of(ResourceOperation.LIST))
        .build();
  }

  private static TimeSlotBooking booking(User requester) {
    return BookingResourceTestFixtures.booking(requester, start(), end(), start(), start());
  }

  private static Date start() {
    return Date.from(Instant.parse("2026-10-25T07:30:00Z"));
  }

  private static Date end() {
    return Date.from(Instant.parse("2026-10-25T09:00:00Z"));
  }
}
