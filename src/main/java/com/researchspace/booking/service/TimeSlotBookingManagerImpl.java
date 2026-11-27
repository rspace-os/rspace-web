package com.researchspace.booking.service;

import static com.researchspace.model.booking.BookingSchedulingSettings.MAX_BOOKING_DURATION_MINUTES;

import com.researchspace.booking.config.BookingResourceAccessConfiguration;
import com.researchspace.booking.config.BookingTimeConfig;
import com.researchspace.booking.dao.BookingConfigurationDao;
import com.researchspace.booking.dao.TimeSlotBookingDao;
import com.researchspace.dao.BookingInstrumentQueryDao;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.dao.query.RsqlCollectionQuery;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingConfigurationState;
import com.researchspace.model.booking.BookingEventKind;
import com.researchspace.model.booking.BookingPrivacy;
import com.researchspace.model.booking.BookingState;
import com.researchspace.model.booking.ResolvedBookableTarget;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.collection.AccessContext;
import com.researchspace.model.collection.AccessResult;
import com.researchspace.model.collection.CollectionDescription;
import com.researchspace.model.collection.FieldSelection;
import com.researchspace.model.collection.FilterExpression;
import com.researchspace.model.collection.IncludeTree;
import com.researchspace.model.collection.Operator;
import com.researchspace.model.collection.RelationshipReadAccess;
import com.researchspace.model.collection.ResourcePage;
import com.researchspace.model.collection.ResourceRegistry;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.field.LocalizedIllegalArgumentException;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InstrumentReadSummary;
import com.researchspace.service.resourceaccess.ResolvedResourceAccess;
import jakarta.persistence.OptimisticLockException;
import jakarta.ws.rs.NotFoundException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/** Transactional policy module for one-off time-slot bookings. */
@Service("timeSlotBookingManager")
@Slf4j
public class TimeSlotBookingManagerImpl implements TimeSlotBookingManager {

  private static final int MAX_PURPOSE_LENGTH = 1000;

  private final TimeSlotBookingDao bookingDao;
  private final BookingConfigurationDao configurationDao;
  private final BookingSchedulingPolicy schedulingPolicy;
  private final InstrumentDao instrumentDao;
  private final BookingInstrumentQueryDao bookingInstruments;
  private final BookingNotificationService bookingNotificationService;
  private final ObjectProvider<ResourceRegistry> resourceRegistry;
  private final ApplicationEventPublisher events;
  private final BookingItemPermissions accessManager;
  private final CollectionDescription<TimeSlotBooking> bookingDescription;
  private final CollectionDescription<BookingConfiguration> configurationDescription;
  private final Clock clock;

  @Autowired
  public TimeSlotBookingManagerImpl(
      @Qualifier("timeSlotBookingDao") TimeSlotBookingDao bookingDao,
      @Qualifier("bookingConfigurationDao") BookingConfigurationDao configurationDao,
      BookingSchedulingPolicy schedulingPolicy,
      InstrumentDao instrumentDao,
      BookingInstrumentQueryDao bookingInstruments,
      BookingNotificationService bookingNotificationService,
      ObjectProvider<ResourceRegistry> resourceRegistry,
      ApplicationEventPublisher events,
      BookingItemPermissions accessManager,
      @Qualifier(BookingResourceAccessConfiguration.TIME_SLOT_BOOKING_DESCRIPTION)
          CollectionDescription<TimeSlotBooking> bookingDescription,
      @Qualifier(BookingResourceAccessConfiguration.BOOKING_CONFIGURATION_DESCRIPTION)
          CollectionDescription<BookingConfiguration> configurationDescription,
      @Qualifier(BookingTimeConfig.INSTITUTION_CLOCK) Clock clock) {
    this.bookingDao = bookingDao;
    this.configurationDao = configurationDao;
    this.schedulingPolicy = schedulingPolicy;
    this.instrumentDao = instrumentDao;
    this.bookingInstruments = bookingInstruments;
    this.bookingNotificationService = bookingNotificationService;
    this.resourceRegistry = resourceRegistry;
    this.events = events;
    this.accessManager = accessManager;
    this.bookingDescription = bookingDescription;
    this.configurationDescription = configurationDescription;
    this.clock = clock;
  }

  @Override
  public ResourcePage<TimeSlotBooking> getBookings(ResourceRequest request, User actor) {
    return getBookings(request, actor, null);
  }

  @Override
  public ResourcePage<TimeSlotBooking> getBookings(
      ResourceRequest request, User actor, RsqlCollectionQuery.Predicate restriction) {
    requireAuthenticated(actor);
    ResourceRequest authorized = authorizeRead(bookingDescription, request, actor);
    ResourcePage<TimeSlotBooking> page =
        restriction == null
            ? bookingDao.getReadableResources(authorized, targetAccess(actor))
            : bookingDao.getCalendarResources(authorized, targetAccess(actor), restriction);
    prepare(page.resources(), actor);
    return page;
  }

  @Override
  public long countBookings(ResourceRequest request, User actor) {
    requireAuthenticated(actor);
    return bookingDao.countReadableResources(
        authorizeRead(bookingDescription, request, actor), targetAccess(actor));
  }

  @Override
  public Optional<TimeSlotBooking> getBooking(Long id, User actor) {
    requireAuthenticated(actor);
    Optional<TimeSlotBooking> booking =
        bookingDao
            .getReadableResources(
                authorizeRead(bookingDescription, idRequest(id), actor), targetAccess(actor))
            .resources()
            .stream()
            .findFirst();
    booking.ifPresent(value -> prepare(List.of(value), actor));
    return booking;
  }

  @Override
  public void requireCanViewAudit(TimeSlotBooking booking, User actor) {
    requireAuthenticated(actor);
    requireCapability(
        booking.getBookingConfiguration(), actor, BookingResourceRoleScheme.VIEW_AUDIT);
  }

  @Override
  public Optional<CalendarSource> getCalendarSource(
      Long configurationId, User actor, Date refreshedAt, int maxEvents)
      throws CalendarSourceTooLargeException {
    Date cutoff = calendarCutoff(actor, refreshedAt, maxEvents);

    Optional<BookingConfiguration> configuration =
        findReadableConfiguration(configurationId, actor);
    if (configuration.isEmpty()) {
      return Optional.empty();
    }
    BookableTargetReference target = configuration.get().getTarget();
    if (target == null || target.type() != BookableTargetType.INSTRUMENT) {
      return Optional.empty();
    }
    InstrumentReadSummary instrument =
        bookingInstruments.getBookingSummaries(Set.of(target.id())).get(target.id());
    if (instrument == null || instrument.deleted()) {
      return Optional.empty();
    }

    List<TimeSlotBooking> bookings =
        bookingDao.findCalendarBookings(configurationId, cutoff, maxEvents + 1);
    validateAndPrepareCalendarBookings(bookings, actor, maxEvents);
    List<CalendarEvent> calendarEvents =
        bookings.stream().map(booking -> CalendarEvent.of(booking, null)).toList();
    return Optional.of(
        new CalendarSource(instrument.name(), configuration.get().getTimeZone(), calendarEvents));
  }

  @Override
  public CalendarSource getUserCalendarSource(User actor, Date refreshedAt, int maxEvents)
      throws CalendarSourceTooLargeException {
    Date cutoff = calendarCutoff(actor, refreshedAt, maxEvents);
    List<TimeSlotBooking> bookings =
        bookingDao.findUserCalendarBookings(actor.getId(), cutoff, maxEvents + 1);
    validateAndPrepareCalendarBookings(bookings, actor, maxEvents);
    Set<Long> targetIds =
        bookings.stream()
            .filter(TimeSlotBooking::isCanViewConfiguration)
            .map(TimeSlotBooking::getVisibleTarget)
            .filter(TimeSlotBookingManagerImpl::isInstrumentTarget)
            .map(BookableTargetReference::id)
            .collect(Collectors.toSet());
    Map<Long, String> itemNames = instrumentDao.getNamesByIds(targetIds);
    List<CalendarEvent> calendarEvents =
        bookings.stream()
            .map(
                booking -> {
                  BookableTargetReference target = booking.getVisibleTarget();
                  String itemName = isInstrumentTarget(target) ? itemNames.get(target.id()) : null;
                  return CalendarEvent.of(booking, itemName);
                })
            .toList();
    return new CalendarSource("bookingCalendarFeed.myBookings", "UTC", calendarEvents, true);
  }

  private static boolean isInstrumentTarget(BookableTargetReference target) {
    return target != null && target.type() == BookableTargetType.INSTRUMENT;
  }

  private Date calendarCutoff(User actor, Date refreshedAt, int maxEvents) {
    requireAuthenticated(actor);
    Objects.requireNonNull(refreshedAt, "Calendar refresh time");
    if (maxEvents < 1) {
      throw new IllegalArgumentException("Calendar event limit must be positive");
    }
    return Date.from(refreshedAt.toInstant().minus(30, ChronoUnit.DAYS));
  }

  private void validateAndPrepareCalendarBookings(
      List<TimeSlotBooking> bookings, User actor, int maxEvents)
      throws CalendarSourceTooLargeException {
    if (bookings.size() > maxEvents) {
      throw new CalendarSourceTooLargeException();
    }
    prepare(bookings, actor);
  }

  @Override
  public TimeSlotBooking createBooking(Create create, User subject, User actor) {
    return createBooking(create, null, subject, actor);
  }

  @Override
  public Optional<TimeSlotBooking> replayCreate(
      Create create, String key, User subject, User actor) {
    requireAuthenticated(subject);
    requireAuthenticated(actor);
    Optional<TimeSlotBooking> existing = bookingDao.findByCreatorAndKey(actor.getId(), key);
    existing.ifPresent(
        booking -> {
          if (!BookingCreateIdentity.fingerprint(create, subject)
              .equals(booking.getIdempotencyFingerprint())) {
            throw new BookingIdempotencyConflictException();
          }
          // A key is not a bearer credential: retain today's ordinary read authorization.
          if (getBooking(booking.getId(), subject).isEmpty()) {
            throw new NotFoundException();
          }
        });
    return existing;
  }

  @Override
  public TimeSlotBooking createBooking(Create create, String key, User subject, User actor) {
    requireAuthenticated(subject);
    Objects.requireNonNull(create, "Create booking command");
    requireInstrument(create.target());
    validateWindow(create.start(), create.end());
    validatePurpose(create.purpose());
    BookingConfiguration configuration =
        BookingCurrentReads.read(
                () -> configurationDao.lockActiveByTarget(create.target().reference()))
            .filter(BookingConfiguration::isEnabled)
            .orElseThrow(BookingTargetUnavailableException::new);
    if (!accessManager
        .resolveForMutation(configuration, subject)
        .hasCapability(
            create.kind() == BookingEventKind.MAINTENANCE
                ? BookingResourceRoleScheme.CREATE_BLOCKOUT
                : BookingResourceRoleScheme.CREATE_BOOKING)) {
      throw new AuthorizationException("errors.api.v2.forbidden");
    }
    BookingSchedulingPolicy.ConflictInterval conflict =
        validateScheduling(configuration, create.kind(), create.start(), create.end());
    requireNoConflict(
        configuration,
        create.start(),
        create.end(),
        conflict,
        null,
        conflictingKinds(configuration, create.kind()),
        create.kind());

    validateWindow(create.start(), create.end());
    Date now = new Date();
    TimeSlotBooking booking = new TimeSlotBooking();
    booking.setIdempotencyKey(key);
    booking.setIdempotencyFingerprint(
        key == null ? null : BookingCreateIdentity.fingerprint(create, subject));
    booking.setBookingConfiguration(configuration);
    booking.setRequester(subject);
    booking.setKind(create.kind());
    booking.setStartTime(create.start());
    booking.setEndTime(create.end());
    booking.setState(BookingState.CONFIRMED);
    booking.setPurpose(create.purpose());
    booking.setDeleted(false);
    booking.setCreatedAt(now);
    booking.setUpdatedAt(now);
    booking.setCreatedBy(actor);
    booking.setUpdatedBy(actor);
    TimeSlotBooking saved = save(booking);
    if (booking.getKind() == BookingEventKind.BOOKING) {
      bookingNotificationService.notify(
          saved, actor, NotificationType.NOTIFICATION_BOOKING_CREATED);
    }
    events.publishEvent(new TimeSlotBookingAuditEvent(actor, subject, saved, AuditAction.CREATE));
    prepare(List.of(saved), subject);
    return saved;
  }

  @Override
  public Optional<TimeSlotBooking> updateBooking(Long id, Patch patch, User subject, User actor) {
    return updateBooking(id, patch, null, subject, actor);
  }

  @Override
  public Optional<TimeSlotBooking> updateBooking(
      Long id, Patch patch, long expectedVersion, User subject, User actor) {
    return updateBooking(id, patch, Long.valueOf(expectedVersion), subject, actor);
  }

  private Optional<TimeSlotBooking> updateBooking(
      Long id, Patch patch, Long expectedVersion, User subject, User actor) {
    requireAuthenticated(subject);
    Objects.requireNonNull(patch, "Patch booking command");
    String cancellationReason = normalizeCancellationReason(patch.cancellationReason());
    validateCancellationReason(cancellationReason, patch.state());
    return bookingDao
        .findReadableById(id, targetAccess(subject))
        .map(
            booking -> {
              BookingConfiguration configuration =
                  BookingCurrentReads.read(
                          () ->
                              configurationDao.lockActiveById(
                                  booking.getBookingConfiguration().getId()))
                      .orElseThrow(BookingTargetUnavailableException::new);
              ResolvedResourceAccess access =
                  accessManager.resolveForMutation(configuration, subject);
              if (!access.hasCapability(BookingResourceRoleScheme.READ_RESOURCE)) {
                return null;
              }
              requireExpectedVersion(booking, expectedVersion);
              requireCanEdit(booking, access, subject);
              if (patch.state() == BookingState.CANCELLED
                  && booking.getState() == BookingState.CANCELLED
                  && patch.start() == null
                  && patch.end() == null
                  && !patch.purposeSupplied()) {
                if (!Objects.equals(cancellationReason, booking.getCancellationReason())) {
                  throw new BookingStateTransitionException();
                }
                prepare(List.of(booking), subject);
                return booking;
              }
              if (patch.state() == BookingState.CONFIRMED
                  && booking.getState() == BookingState.CANCELLED) {
                return restore(booking, configuration, patch, subject, actor);
              }
              if (booking.getState() != BookingState.CONFIRMED) {
                throw new BookingStateTransitionException();
              }
              if (!booking.getStartTime().toInstant().isAfter(clock.instant())) {
                throw new BookingStateTransitionException();
              }
              Instant previousStart = booking.getStartTime().toInstant();
              Instant previousEnd = booking.getEndTime().toInstant();
              Date start = patch.start() == null ? booking.getStartTime() : patch.start();
              Date end = patch.end() == null ? booking.getEndTime() : patch.end();
              boolean intervalChanged =
                  !start.equals(booking.getStartTime()) || !end.equals(booking.getEndTime());
              if (intervalChanged) {
                validateWindow(start, end);
                if (!configuration.isEnabled()) {
                  throw new BookingTargetUnavailableException();
                }
                BookingSchedulingPolicy.ConflictInterval conflict =
                    validateScheduling(configuration, booking.getKind(), start, end);
                requireNoConflict(
                    configuration,
                    start,
                    end,
                    conflict,
                    booking.getId(),
                    conflictingKinds(configuration, booking.getKind()),
                    booking.getKind());
              }
              if (patch.purposeSupplied()) {
                validatePurpose(patch.purpose());
                booking.setPurpose(patch.purpose());
              }
              if (patch.state() != null) {
                if (patch.state() != BookingState.CANCELLED
                    || booking.getState() != BookingState.CONFIRMED) {
                  throw new BookingStateTransitionException();
                }
                booking.setState(BookingState.CANCELLED);
                booking.setCancellationReason(cancellationReason);
              }
              booking.setStartTime(start);
              booking.setEndTime(end);
              booking.setUpdatedAt(new Date());
              booking.setUpdatedBy(actor);
              TimeSlotBooking saved = save(booking);
              if (booking.getKind() == BookingEventKind.BOOKING
                  && patch.state() == BookingState.CANCELLED) {
                bookingNotificationService.notify(
                    saved, actor, NotificationType.NOTIFICATION_BOOKING_CANCELLED);
              } else if (booking.getKind() == BookingEventKind.BOOKING && intervalChanged) {
                bookingNotificationService.notifyChanged(saved, actor, previousStart, previousEnd);
              }
              events.publishEvent(
                  new TimeSlotBookingAuditEvent(actor, subject, saved, AuditAction.WRITE));
              prepare(List.of(saved), subject);
              return saved;
            })
        .flatMap(Optional::ofNullable);
  }

  private static void requireExpectedVersion(TimeSlotBooking booking, Long expectedVersion) {
    if (expectedVersion != null && booking.getVersion() != expectedVersion) {
      throw new BookingConcurrentModificationException();
    }
  }

  private static Instrument requireInstrument(ResolvedBookableTarget target) {
    if (target == null
        || target.reference().type() != BookableTargetType.INSTRUMENT
        || !(target.entity() instanceof Instrument instrument)
        || instrument.isTemplate()
        || instrument.isDeleted()
        || !target.reference().id().equals(instrument.getId())) {
      throw new InvalidBookableTargetException();
    }
    return instrument;
  }

  private static void requireCanEdit(
      TimeSlotBooking booking, ResolvedResourceAccess access, User subject) {
    boolean ownBooking =
        booking.getKind() == BookingEventKind.BOOKING && isRequester(booking, subject);
    boolean mayEdit =
        access.hasCapability(BookingResourceRoleScheme.MANAGE_ALL_EVENTS)
            || (ownBooking && access.hasCapability(BookingResourceRoleScheme.MANAGE_OWN_BOOKINGS));
    if (!mayEdit) {
      throw new AuthorizationException("errors.api.v2.forbidden");
    }
  }

  private void prepare(List<TimeSlotBooking> bookings, User actor) {
    Map<Long, BookingConfiguration> accesses = new LinkedHashMap<>();
    bookings.forEach(
        booking -> {
          BookingConfiguration configuration = booking.getBookingConfiguration();
          accesses.put(configuration.getId(), configuration);
        });
    Map<Long, ResolvedResourceAccess> resolved = accessManager.resolveAll(accesses.values(), actor);
    var targets =
        bookingInstruments.getBookingSummaries(
            bookings.stream()
                .map(booking -> booking.getBookingConfiguration().getTarget().id())
                .collect(Collectors.toSet()));
    for (TimeSlotBooking booking : bookings) {
      booking.getRequester().getUsername();
      booking.getRequester().getFullName();
      if (booking.getCreatedBy() != null) {
        booking.getCreatedBy().getUsername();
        booking.getCreatedBy().getFullName();
      }
      ResolvedResourceAccess access =
          resolved.getOrDefault(
              booking.getBookingConfiguration().getId(), ResolvedResourceAccess.none());
      boolean currentRole = access.hasCapability(BookingResourceRoleScheme.READ_RESOURCE);
      boolean ownBooking = isRequester(booking, actor);
      boolean mayManage =
          (access.hasCapability(BookingResourceRoleScheme.MANAGE_ALL_EVENTS)
              || (booking.getKind() == BookingEventKind.BOOKING
                  && ownBooking
                  && access.hasCapability(BookingResourceRoleScheme.MANAGE_OWN_BOOKINGS)));
      boolean futureConfirmed =
          !booking.isDeleted()
              && booking.getState() == BookingState.CONFIRMED
              && booking.getStartTime().toInstant().isAfter(clock.instant());
      boolean canCancel = mayManage && futureConfirmed;
      booking.prepareView(
          currentRole || ownBooking ? BookingPrivacy.FULL : BookingPrivacy.BUSY,
          canCancel
              && booking.getBookingConfiguration().getState() == BookingConfigurationState.ACTIVE,
          canCancel,
          currentRole);
      var target = targets.get(booking.getBookingConfiguration().getTarget().id());
      booking.prepareLocation(target == null ? null : target.parentContainerId());
    }
  }

  /**
   * Rejects the requested interval when it overlaps another event, and otherwise when its
   * buffer-expanded conflict interval does. Checking the requested interval first tells the caller
   * whether moving the booking slightly would be enough.
   */
  private void requireNoConflict(
      BookingConfiguration configuration,
      Date start,
      Date end,
      BookingSchedulingPolicy.ConflictInterval buffered,
      Long excludedId,
      Set<BookingEventKind> includedKinds,
      BookingEventKind requestedKind) {
    Optional<TimeSlotBooking> overlap =
        BookingCurrentReads.read(
            () ->
                bookingDao.findFirstOverlap(
                    configuration.getId(), start, end, excludedId, includedKinds));
    if (overlap.isPresent()) {
      throw new BookingOverlapException(ConflictingEvent.of(overlap.get()));
    }
    long before = configuration.getBufferBeforeMinutes();
    long after = configuration.getBufferAfterMinutes();
    if (before + after == 0) return;
    for (BookingEventKind existingKind : includedKinds) {
      boolean maintenance = requestedKind == BookingEventKind.MAINTENANCE;
      if (maintenance && existingKind == BookingEventKind.MAINTENANCE) continue;
      long startGap =
          maintenance ? after : existingKind == BookingEventKind.BOOKING ? before + after : before;
      long endGap =
          maintenance ? before : existingKind == BookingEventKind.BOOKING ? before + after : after;
      Date searchStart = Date.from(start.toInstant().minus(startGap, ChronoUnit.MINUTES));
      Date searchEnd = Date.from(end.toInstant().plus(endGap, ChronoUnit.MINUTES));
      Optional<TimeSlotBooking> bufferConflict =
          BookingCurrentReads.read(
              () ->
                  bookingDao.findFirstOverlap(
                      configuration.getId(),
                      searchStart,
                      searchEnd,
                      excludedId,
                      Set.of(existingKind)));
      if (bufferConflict.isPresent()) {
        throw new BookingBufferConflictException(
            ConflictingEvent.of(bufferConflict.get()), before, after);
      }
    }
  }

  private BookingSchedulingPolicy.ConflictInterval validateScheduling(
      BookingConfiguration configuration, BookingEventKind kind, Date start, Date end) {
    return kind == BookingEventKind.MAINTENANCE
        ? schedulingPolicy.validateMaintenance(configuration, start, end)
        : schedulingPolicy.validate(configuration, start, end);
  }

  private static Set<BookingEventKind> conflictingKinds(
      BookingConfiguration configuration, BookingEventKind kind) {
    if (kind == BookingEventKind.BOOKING && configuration.isAllowDoubleBooking()) {
      return Set.of(BookingEventKind.MAINTENANCE);
    }
    return Set.of(BookingEventKind.BOOKING, BookingEventKind.MAINTENANCE);
  }

  private static boolean isRequester(TimeSlotBooking booking, User subject) {
    return subject != null
        && booking.getRequester() != null
        && subject.getId() != null
        && Objects.equals(subject.getId(), booking.getRequester().getId());
  }

  private TimeSlotBooking save(TimeSlotBooking booking) {
    try {
      return bookingDao.saveAndFlush(booking);
    } catch (OptimisticLockException | ObjectOptimisticLockingFailureException exception) {
      throw new BookingConcurrentModificationException();
    }
  }

  private void validateWindow(Date start, Date end) {
    if (start == null || end == null || !end.after(start)) {
      throw new BookingWindowException();
    }
    if (!start.toInstant().isAfter(clock.instant())) {
      throw new BookingStartInPastException();
    }
    if (Duration.between(start.toInstant(), end.toInstant())
            .compareTo(Duration.ofMinutes(MAX_BOOKING_DURATION_MINUTES))
        > 0) {
      throw new BookingDurationException();
    }
  }

  private static void validatePurpose(String purpose) {
    if (purpose != null && purpose.length() > MAX_PURPOSE_LENGTH) {
      throw new LocalizedIllegalArgumentException(
          "errors.booking.timeSlotBooking.purpose.length", MAX_PURPOSE_LENGTH);
    }
  }

  private static String normalizeCancellationReason(String reason) {
    if (reason == null) {
      return null;
    }
    String normalized = reason.strip();
    if (normalized.isEmpty()) {
      return null;
    }
    if (normalized.length() > 500) {
      throw new BookingCancellationReasonLengthException();
    }
    return normalized;
  }

  /**
   * Returns a cancelled booking to its slot, as if it were booked again now: the start must still
   * be ahead, the bookable item enabled, and the slot must pass the current scheduling rules and be
   * free of other bookings and buffers. Only the state may change in the same request.
   */
  private TimeSlotBooking restore(
      TimeSlotBooking booking,
      BookingConfiguration configuration,
      Patch patch,
      User subject,
      User actor) {
    if (patch.start() != null || patch.end() != null || patch.purposeSupplied()) {
      throw new BookingStateTransitionException();
    }
    if (!booking.getStartTime().toInstant().isAfter(clock.instant())) {
      throw new BookingStateTransitionException();
    }
    if (!configuration.isEnabled()) {
      throw new BookingTargetUnavailableException();
    }
    Date start = booking.getStartTime();
    Date end = booking.getEndTime();
    BookingSchedulingPolicy.ConflictInterval conflict =
        validateScheduling(configuration, booking.getKind(), start, end);
    requireNoConflict(
        configuration,
        start,
        end,
        conflict,
        booking.getId(),
        conflictingKinds(configuration, booking.getKind()),
        booking.getKind());
    booking.setState(BookingState.CONFIRMED);
    booking.setCancellationReason(null);
    booking.setUpdatedAt(new Date());
    booking.setUpdatedBy(actor);
    TimeSlotBooking saved = save(booking);
    if (booking.getKind() == BookingEventKind.BOOKING) {
      bookingNotificationService.notifyRestored(saved, actor);
    }
    events.publishEvent(new TimeSlotBookingAuditEvent(actor, subject, saved, AuditAction.WRITE));
    prepare(List.of(saved), subject);
    return saved;
  }

  private static void validateCancellationReason(String reason, BookingState state) {
    if (reason != null && state != BookingState.CANCELLED) {
      throw new BookingCancellationReasonRequiresCancelException();
    }
  }

  private RelationshipReadAccess targetAccess(User actor) {
    return RelationshipReadAccess.forActor(resourceRegistry.getObject(), actor);
  }

  private Optional<BookingConfiguration> findReadableConfiguration(Long id, User subject) {
    return configurationDao
        .getResources(
            authorizeRead(configurationDescription, idRequest(id), subject),
            1,
            targetAccess(subject))
        .stream()
        .findFirst();
  }

  private static <T> ResourceRequest authorizeRead(
      CollectionDescription<T> description, ResourceRequest request, User subject) {
    AccessResult access =
        description
            .accessPolicy()
            .readAccess()
            .check(
                new AccessContext(
                    subject, AccessContext.Operation.READ, description.resourceName()));
    if (access.isDenied()) {
      throw new AuthorizationException("errors.api.v2.authenticationRequired");
    }
    return access.constraintOrEmpty().map(request::restrict).orElse(request);
  }

  private void requireCapability(
      BookingConfiguration configuration, User subject, String capability) {
    if (!accessManager.resolve(configuration, subject).hasCapability(capability)) {
      throw new AuthorizationException("errors.api.v2.forbidden");
    }
  }

  private static ResourceRequest idRequest(Long id) {
    return new ResourceRequest(
        new FilterExpression.Comparison("id", Operator.EQUAL, List.of(id), false),
        List.of(),
        new ResourceRequest.Page(1, 1),
        FieldSelection.all(),
        IncludeTree.empty());
  }

  private static void requireAuthenticated(User actor) {
    if (actor == null) {
      throw new AuthorizationException("errors.api.v2.authenticationRequired");
    }
  }
}
