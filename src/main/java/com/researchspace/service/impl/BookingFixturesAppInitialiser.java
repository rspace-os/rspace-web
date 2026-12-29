package com.researchspace.service.impl;

import com.researchspace.booking.dao.BookingConfigurationDao;
import com.researchspace.booking.dao.TimeSlotBookingDao;
import com.researchspace.booking.service.BookingConfigurationManager;
import com.researchspace.booking.service.TimeSlotBookingManager;
import com.researchspace.dao.ContainerDao;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.dao.UserDao;
import com.researchspace.model.GroupType;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingConfigurationState;
import com.researchspace.model.booking.BookingEventKind;
import com.researchspace.model.booking.BookingOpeningHoursEntry;
import com.researchspace.model.booking.BookingSchedulingSettings;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InventoryRecord.InventorySharingMode;
import com.researchspace.service.AfterCommit;
import com.researchspace.service.IContentInitializer;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.inventory.ContainerApiManager;
import com.researchspace.service.inventory.InstrumentEntityApiManager;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Adds booking fixtures on first deployment when feature-branch instance seeding is enabled. */
public class BookingFixturesAppInitialiser extends AbstractAppInitializor {

  private static final String FIXTURE_USER = "user1a";
  private static final String RESTRICTED_INSTRUMENT_OWNER = "user2b";
  private static final String RESTRICTED_CONTAINER_OWNER = "user3c";
  private static final ZoneId FIXTURE_DATE_ZONE = ZoneId.of("Europe/Berlin");
  private static final int BUSY_CALENDAR_INSTRUMENT_COUNT = 500;
  private static final int BUSY_CALENDAR_EVENTS_PER_INSTRUMENT = 2;
  private static final List<String> SEARCH_EVENT_FIXTURE_MESSAGE_KEYS =
      List.of(
          "bookingFixtures.purposes.auroraCalibration",
          "bookingFixtures.purposes.beaconCellImaging",
          "bookingFixtures.purposes.cometProteomics");
  private static final int SEARCH_EVENT_FIXTURE_COUNT = SEARCH_EVENT_FIXTURE_MESSAGE_KEYS.size();
  private static final List<BookingOpeningHoursEntry> STANDARD_FIXTURE_OPENING_HOURS =
      schedule("08:00", "17:00", 1, 2, 3, 4, 5, 6, 7);
  static final BookingSchedulingSettings.Patch BLOCKOUT_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null, STANDARD_FIXTURE_OPENING_HOURS, null, null, null, null);
  static final BookingSchedulingSettings.Patch ALERT_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          15L, STANDARD_FIXTURE_OPENING_HOURS, null, null, 60L, false);

  /**
   * The restricted-location plate reader is view-only for {@code user1a}: as PI of the owner's
   * group it reads the owner-only item but can neither book it nor edit its configuration. Closed
   * on Wednesdays with shorter Thursday hours, so the Calendar shades closures on a read-only row.
   */
  static final BookingSchedulingSettings.Patch VIEW_ONLY_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null,
          List.of(
              new BookingOpeningHoursEntry(1, "08:00", "17:00"),
              new BookingOpeningHoursEntry(2, "08:00", "17:00"),
              new BookingOpeningHoursEntry(4, "10:00", "14:00"),
              new BookingOpeningHoursEntry(5, "08:00", "17:00"),
              new BookingOpeningHoursEntry(6, "08:00", "17:00"),
              new BookingOpeningHoursEntry(7, "08:00", "17:00")),
          null,
          null,
          null,
          null);

  /** The New York electron microscope closes at weekends and at noon on Fridays. */
  static final BookingSchedulingSettings.Patch WEEKDAY_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null,
          List.of(
              new BookingOpeningHoursEntry(1, "08:00", "18:00"),
              new BookingOpeningHoursEntry(2, "08:00", "18:00"),
              new BookingOpeningHoursEntry(3, "08:00", "18:00"),
              new BookingOpeningHoursEntry(4, "08:00", "18:00"),
              new BookingOpeningHoursEntry(5, "08:00", "12:00")),
          null,
          null,
          null,
          null);

  /**
   * The UTC mass spectrometer accepts overlapping bookings. It is closed on Sundays and open all
   * day on Wednesdays, although its shared hours are partial.
   */
  static final BookingSchedulingSettings.Patch DOUBLE_BOOKING_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null,
          List.of(
              new BookingOpeningHoursEntry(1, "08:00", "20:00"),
              new BookingOpeningHoursEntry(2, "08:00", "20:00"),
              new BookingOpeningHoursEntry(3, "00:00", "24:00"),
              new BookingOpeningHoursEntry(4, "08:00", "20:00"),
              new BookingOpeningHoursEntry(5, "08:00", "20:00"),
              new BookingOpeningHoursEntry(6, "08:00", "20:00")),
          null,
          null,
          null,
          true);

  /** The deleted-location sequencer is open around the clock on weekdays only. */
  static final BookingSchedulingSettings.Patch WEEKDAY_ALL_DAY_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null, schedule("00:00", "24:00", 1, 2, 3, 4, 5), null, null, null, null);

  /**
   * The no-parent centrifuge is open around the clock except on Sundays, so a Saturday booking can
   * end at the midnight before the closed day.
   */
  static final BookingSchedulingSettings.Patch MIDNIGHT_CLOSE_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null, schedule("00:00", "24:00", 1, 2, 3, 4, 5, 6), null, null, null, null);

  /** Auckland's working day falls overnight for a European viewer. */
  static final BookingSchedulingSettings.Patch AUCKLAND_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null, STANDARD_FIXTURE_OPENING_HOURS, null, null, null, null);

  /** Honolulu's evening hours fall on the next European day, so the weekdays differ. */
  static final BookingSchedulingSettings.Patch HONOLULU_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          null, schedule("17:00", "23:00", 1, 2, 3, 4, 5, 6), null, null, null, null);

  /** Kolkata's UTC+05:30 offset moves quarter-hour slots onto :15 and :45 for most viewers. */
  static final BookingSchedulingSettings.Patch KOLKATA_FIXTURE_SETTINGS =
      new BookingSchedulingSettings.Patch(
          15L, schedule("09:00", "17:30", 1, 2, 3, 4, 5, 6, 7), null, null, null, null);

  private final String devUserPassword;
  private final UserDao userDao;
  private final ContainerDao containerDao;
  private final InstrumentDao instrumentDao;
  private final TransactionTemplate fixtureTransaction;
  private final boolean featureBranchInstance;
  private final IContentInitializer contentInitializer;
  private boolean initialDeployment;
  private final BookingInventoryFixtureFactory inventoryFixtures;
  private final BookingSchedulingFixtureFactory schedulingFixtures;

  public BookingFixturesAppInitialiser(
      String devUserPassword,
      UserDao userDao,
      ContainerDao containerDao,
      InstrumentDao instrumentDao,
      ContainerApiManager containerManager,
      InstrumentEntityApiManager instrumentManager,
      MessageSourceUtils messages,
      BookingConfigurationManager configurationManager,
      TimeSlotBookingManager bookingManager,
      BookingConfigurationDao configurationDao,
      TimeSlotBookingDao bookingDao,
      PlatformTransactionManager transactionManager,
      boolean featureBranchInstance,
      IContentInitializer contentInitializer) {
    this.devUserPassword = devUserPassword;
    this.featureBranchInstance = featureBranchInstance;
    this.contentInitializer = contentInitializer;
    this.userDao = userDao;
    this.containerDao = containerDao;
    this.instrumentDao = instrumentDao;
    this.inventoryFixtures =
        new BookingInventoryFixtureFactory(
            containerDao, instrumentDao, containerManager, instrumentManager, messages);
    this.schedulingFixtures =
        new BookingSchedulingFixtureFactory(
            configurationManager, bookingManager, configurationDao, bookingDao);
    this.fixtureTransaction = new TransactionTemplate(transactionManager);
    this.fixtureTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public void onInitialAppDeployment() {
    initialDeployment = true;
  }

  @Override
  public void onAppStartup(ApplicationContext applicationContext) {
    if (!initialDeployment || !featureBranchInstance) {
      return;
    }
    initialDeployment = false;
    AfterCommit.runAfterCompletion(this::createFixturesInCommittedStages);
  }

  // Start only after committed completion has cleared the startup transaction's booking state.
  // Each fixture stage still needs its own transaction.
  private void createFixturesInCommittedStages() {
    FixtureIds fixtureIds = fixtureTransaction.execute(ignored -> createInventoryFixtures());
    if (fixtureIds == null) {
      return;
    }
    fixtureTransaction.executeWithoutResult(ignored -> createBookingFixtures(fixtureIds));
  }

  private FixtureIds createInventoryFixtures() {
    User owner = userDao.getOptionalUserByUsername(FIXTURE_USER).orElse(null);
    User restrictedInstrumentOwner =
        userDao.getOptionalUserByUsername(RESTRICTED_INSTRUMENT_OWNER).orElse(null);
    User restrictedContainerOwner =
        userDao.getOptionalUserByUsername(RESTRICTED_CONTAINER_OWNER).orElse(null);
    User sysadmin = userDao.getOptionalUserByUsername(SYSADMIN_UNAME).orElse(null);
    if (owner == null
        || restrictedInstrumentOwner == null
        || restrictedContainerOwner == null
        || sysadmin == null
        || owner.getId() == null
        || restrictedInstrumentOwner.getId() == null
        || restrictedContainerOwner.getId() == null
        || sysadmin.getId() == null) {
      log.info("Skipping booking fixtures because the Docker development users are unavailable");
      return null;
    }

    for (User user : List.of(owner, restrictedInstrumentOwner, restrictedContainerOwner)) {
      if (!user.isContentInitialized()) {
        asUser(user.getUsername(), devUserPassword, () -> contentInitializer.init(user.getId()));
      }
    }
    boolean viewOnlyRelationshipExists =
        restrictedInstrumentOwner.getGroups().stream()
            .filter(group -> group.isLabGroup())
            .anyMatch(group -> owner.hasRoleInGroup(group, RoleInGroup.PI));
    if (!viewOnlyRelationshipExists) {
      asUser(
          SYSADMIN_UNAME,
          SYSADMIN_PWD,
          () ->
              grpStrategy.createAndSaveGroup(
                  owner, sysadmin, GroupType.LAB_GROUP, owner, restrictedInstrumentOwner));
    }

    List<Instrument> bookingCardInstruments = new ArrayList<>();
    FixtureInstruments ownedInstruments =
        asUser(
            FIXTURE_USER,
            devUserPassword,
            () -> {
              Instrument confocal =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.confocal"), owner);
              inventoryFixtures.moveToParent(
                  confocal,
                  inventoryFixtures.ensureContainer(
                      inventoryFixtures.message("bookingFixtures.containers.imagingLab"),
                      owner,
                      false));

              Instrument electronMicroscope =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.electronMicroscope"),
                      owner);
              inventoryFixtures.moveToParent(
                  electronMicroscope,
                  inventoryFixtures.ensureContainer(
                      inventoryFixtures.message("bookingFixtures.containers.cryoEmSuite"),
                      owner,
                      false));

              Instrument massSpectrometer =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.massSpectrometer"),
                      owner);
              inventoryFixtures.moveToParent(
                  massSpectrometer, containerDao.getWorkbenchForUser(owner));

              Instrument flowCytometer =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.flowCytometer"),
                      owner);
              inventoryFixtures.moveToParent(
                  flowCytometer,
                  inventoryFixtures.ensureContainer(
                      inventoryFixtures.message(
                          "bookingFixtures.containers.longCellAnalysisFacility"),
                      owner,
                      false));

              Instrument noParentCentrifuge =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.noParentCentrifuge"),
                      owner);
              inventoryFixtures.removeFromParent(noParentCentrifuge);

              Instrument deletedLocationSequencer =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message(
                          "bookingFixtures.instruments.deletedLocationSequencer"),
                      owner);
              Container deletedParent =
                  inventoryFixtures.ensureContainer(
                      inventoryFixtures.message("bookingFixtures.containers.deletedInstrumentRoom"),
                      owner,
                      true);
              if (deletedParent.isDeleted()
                  && !inventoryFixtures.hasParent(deletedLocationSequencer, deletedParent)) {
                deletedParent.setRecordDeleted(false);
                containerDao.save(deletedParent);
              }
              inventoryFixtures.moveToParent(deletedLocationSequencer, deletedParent);
              if (!deletedParent.isDeleted()) {
                deletedParent.setRecordDeleted(true);
                containerDao.save(deletedParent);
              }

              for (String key :
                  List.of(
                      "bookingFixtures.instruments.bookingCardSetup",
                      "bookingFixtures.instruments.bookingCardBook",
                      "bookingFixtures.instruments.bookingCardDisabled",
                      "bookingFixtures.instruments.bookingCardArchived")) {
                bookingCardInstruments.add(
                    inventoryFixtures.ensureInstrument(inventoryFixtures.message(key), owner));
              }

              List<Instrument> busyCalendar =
                  inventoryFixtures.ensureBusyCalendarInstruments(
                      owner, BUSY_CALENDAR_INSTRUMENT_COUNT);
              return new FixtureInstruments(
                  confocal,
                  electronMicroscope,
                  massSpectrometer,
                  flowCytometer,
                  noParentCentrifuge,
                  deletedLocationSequencer,
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.bookingAlerts"),
                      owner),
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.aucklandPcrCycler"),
                      owner),
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message(
                          "bookingFixtures.instruments.honoluluDiffractometer"),
                      owner),
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message(
                          "bookingFixtures.instruments.kolkataNmrSpectrometer"),
                      owner),
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message("bookingFixtures.instruments.closedDayIncubator"),
                      owner),
                  busyCalendar);
            });

    Instrument restrictedLocationPlateReader =
        asUser(
            RESTRICTED_INSTRUMENT_OWNER,
            devUserPassword,
            () -> {
              Instrument instrument =
                  inventoryFixtures.ensureInstrument(
                      inventoryFixtures.message(
                          "bookingFixtures.instruments.restrictedLocationPlateReader"),
                      restrictedInstrumentOwner);
              instrument.setSharingMode(InventorySharingMode.OWNER_ONLY);
              instrumentDao.save(instrument);
              return instrument;
            });

    Container restrictedParent =
        asUser(
            RESTRICTED_CONTAINER_OWNER,
            devUserPassword,
            () -> {
              Container container =
                  inventoryFixtures.ensureContainer(
                      inventoryFixtures.message(
                          "bookingFixtures.containers.restrictedInstrumentRoom"),
                      restrictedContainerOwner,
                      false);
              container.setSharingMode(InventorySharingMode.OWNER_ONLY);
              containerDao.save(container);
              return container;
            });
    inventoryFixtures.moveToParent(restrictedLocationPlateReader, restrictedParent);

    return new FixtureIds(
        owner.getId(),
        sysadmin.getId(),
        new FixtureInstrumentIds(
            ownedInstruments.confocal().getId(),
            ownedInstruments.electronMicroscope().getId(),
            ownedInstruments.massSpectrometer().getId(),
            ownedInstruments.flowCytometer().getId(),
            ownedInstruments.noParentCentrifuge().getId(),
            ownedInstruments.deletedLocationSequencer().getId(),
            ownedInstruments.bookingAlerts().getId(),
            restrictedLocationPlateReader.getId(),
            ownedInstruments.aucklandPcrCycler().getId(),
            ownedInstruments.honoluluDiffractometer().getId(),
            ownedInstruments.kolkataNmrSpectrometer().getId(),
            ownedInstruments.closedDayIncubator().getId()),
        bookingCardInstruments.stream().map(Instrument::getId).toList(),
        ownedInstruments.busyCalendar().stream().map(Instrument::getId).toList());
  }

  private void createBookingFixtures(FixtureIds fixtureIds) {
    User owner = userDao.get(fixtureIds.ownerId());
    User sysadmin = userDao.get(fixtureIds.sysadminId());
    FixtureInstrumentIds ids = fixtureIds.instruments();
    List<Instrument> bookingCardInstruments =
        reloadInstruments(fixtureIds.bookingCardInstrumentIds());
    List<Instrument> busyCalendarInstruments =
        reloadInstruments(fixtureIds.busyCalendarInstrumentIds());
    FixtureConfigurations fixtures =
        asUser(
            SYSADMIN_UNAME,
            SYSADMIN_PWD,
            () -> {
              FixtureConfigurations configured =
                  new FixtureConfigurations(
                      configured(
                          ids.confocal(), "Europe/Berlin", BLOCKOUT_FIXTURE_SETTINGS, sysadmin),
                      configured(
                          ids.electronMicroscope(),
                          "America/New_York",
                          WEEKDAY_FIXTURE_SETTINGS,
                          sysadmin),
                      configured(
                          ids.massSpectrometer(), "UTC", DOUBLE_BOOKING_FIXTURE_SETTINGS, sysadmin),
                      configured(
                          ids.flowCytometer(),
                          "Asia/Singapore",
                          BookingSchedulingSettings.Patch.empty(),
                          sysadmin),
                      configured(
                          ids.noParentCentrifuge(),
                          "Europe/Berlin",
                          MIDNIGHT_CLOSE_FIXTURE_SETTINGS,
                          sysadmin),
                      configured(
                          ids.deletedLocationSequencer(),
                          "Europe/Berlin",
                          WEEKDAY_ALL_DAY_FIXTURE_SETTINGS,
                          sysadmin),
                      configured(
                          ids.bookingAlerts(), "Europe/Berlin", ALERT_FIXTURE_SETTINGS, sysadmin),
                      configured(
                          ids.restrictedLocationPlateReader(),
                          "Europe/Berlin",
                          VIEW_ONLY_FIXTURE_SETTINGS,
                          sysadmin),
                      configured(
                          ids.aucklandPcrCycler(),
                          "Pacific/Auckland",
                          AUCKLAND_FIXTURE_SETTINGS,
                          sysadmin),
                      configured(
                          ids.honoluluDiffractometer(),
                          "Pacific/Honolulu",
                          HONOLULU_FIXTURE_SETTINGS,
                          sysadmin),
                      configured(
                          ids.kolkataNmrSpectrometer(),
                          "Asia/Kolkata",
                          KOLKATA_FIXTURE_SETTINGS,
                          sysadmin),
                      // Opens every day until its events exist; the last sysadmin block closes two
                      // days.
                      configured(
                          ids.closedDayIncubator(),
                          "Europe/Berlin",
                          BookingSchedulingSettings.Patch.empty(),
                          sysadmin),
                      busyCalendarInstruments.stream()
                          .map(
                              instrument ->
                                  new ConfiguredInstrument(
                                      instrument,
                                      schedulingFixtures.ensureConfigurationState(
                                          instrument,
                                          true,
                                          BookingConfigurationState.ACTIVE,
                                          sysadmin)))
                          .toList());

              schedulingFixtures.ensureConfigurationState(
                  bookingCardInstruments.get(1), true, BookingConfigurationState.ACTIVE, sysadmin);
              schedulingFixtures.ensureConfigurationState(
                  bookingCardInstruments.get(2), false, BookingConfigurationState.ACTIVE, sysadmin);
              schedulingFixtures.ensureConfigurationState(
                  bookingCardInstruments.get(3),
                  true,
                  BookingConfigurationState.ARCHIVED,
                  sysadmin);
              return configured;
            });

    LocalDate fixtureDate = LocalDate.now(FIXTURE_DATE_ZONE).plusDays(1);
    asUser(
        FIXTURE_USER,
        devUserPassword,
        () -> {
          ensureBooking(
              fixtures.confocal(),
              fixtureDate,
              LocalTime.of(9, 0),
              LocalTime.of(10, 30),
              "bookingFixtures.purposes.cellImaging",
              owner);
          ensureBooking(
              fixtures.confocal(),
              fixtureDate,
              LocalTime.of(13, 0),
              LocalTime.of(14, 0),
              "bookingFixtures.purposes.calibrationRun",
              owner);
          ensureBooking(
              fixtures.electronMicroscope(),
              firstOpenDayOnOrAfter(
                  fixtureDate,
                  BookingSchedulingSettings.from(fixtures.electronMicroscope().configuration())),
              LocalTime.of(10, 0),
              LocalTime.of(12, 0),
              "bookingFixtures.purposes.ultrastructureImaging",
              owner);
          LocalDate massSpectrometerDate =
              firstOpenDayOnOrAfter(
                  fixtureDate,
                  BookingSchedulingSettings.from(fixtures.massSpectrometer().configuration()));
          ensureBooking(
              fixtures.massSpectrometer(),
              massSpectrometerDate,
              LocalTime.of(8, 0),
              LocalTime.of(9, 30),
              "bookingFixtures.purposes.proteomicsRun",
              owner);
          ensureBooking(
              fixtures.massSpectrometer(),
              massSpectrometerDate,
              LocalTime.of(8, 30),
              LocalTime.of(9, 30),
              "bookingFixtures.purposes.overlappingProteomicsRun",
              owner);
          ensureBooking(
              fixtures.flowCytometer(),
              fixtureDate,
              LocalTime.of(14, 0),
              LocalTime.of(16, 0),
              "bookingFixtures.purposes.cellSorting",
              owner);
          ensureBooking(
              fixtures.flowCytometer(),
              fixtureDate,
              LocalTime.of(23, 30),
              LocalTime.of(0, 30),
              "bookingFixtures.purposes.overnightAnalysis",
              owner);
          ensureBooking(
              fixtures.noParentCentrifuge(),
              fixtureDate.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)),
              LocalTime.of(22, 0),
              LocalTime.of(0, 0),
              "bookingFixtures.purposes.lateSpin",
              owner);
          LocalDate sequencerMonday = fixtureDate.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
          schedulingFixtures.ensureEvent(
              fixtures.deletedLocationSequencer().instrument(),
              fixtures.deletedLocationSequencer().configuration(),
              sequencerMonday.atStartOfDay(),
              sequencerMonday.plusDays(2).atStartOfDay(),
              BookingEventKind.BOOKING,
              inventoryFixtures.message("bookingFixtures.purposes.twoDaySequencingRun"),
              owner);
          // Auckland's 09:00 is the previous European evening, so start a day later to stay future.
          ensureBooking(
              fixtures.aucklandPcrCycler(),
              fixtureDate.plusDays(1),
              LocalTime.of(9, 0),
              LocalTime.of(10, 0),
              "bookingFixtures.purposes.pcrAmplification",
              owner);
          ensureBooking(
              fixtures.honoluluDiffractometer(),
              firstOpenDayOnOrAfter(
                  fixtureDate,
                  BookingSchedulingSettings.from(
                      fixtures.honoluluDiffractometer().configuration())),
              LocalTime.of(18, 0),
              LocalTime.of(19, 0),
              "bookingFixtures.purposes.crystalScreening",
              owner);
          ensureBooking(
              fixtures.kolkataNmrSpectrometer(),
              fixtureDate,
              LocalTime.of(10, 15),
              LocalTime.of(11, 30),
              "bookingFixtures.purposes.quarterHourNmr",
              owner);
          ensureBooking(
              fixtures.closedDayIncubator(),
              fixtureDate.plusDays(2),
              LocalTime.of(10, 0),
              LocalTime.of(11, 0),
              "bookingFixtures.purposes.closedDayBooking",
              owner);

          LocalDate busyCalendarWeekStart =
              fixtureDate.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
          List<ConfiguredInstrument> busyCalendar = fixtures.busyCalendar();
          for (int instrumentIndex = 0; instrumentIndex < busyCalendar.size(); instrumentIndex++) {
            LocalDate bookingDate = busyCalendarWeekStart.plusDays(instrumentIndex % 7);
            for (int eventIndex = 0;
                eventIndex < BUSY_CALENDAR_EVENTS_PER_INSTRUMENT;
                eventIndex++) {
              int startHour = 8 + (instrumentIndex % 4) + (eventIndex * 5);
              ensureBooking(
                  busyCalendar.get(instrumentIndex),
                  bookingDate,
                  LocalTime.of(startHour, 0),
                  LocalTime.of(startHour, 45),
                  "bookingFixtures.purposes.busyCalendar",
                  owner);
            }
          }
          for (int searchIndex = 0;
              searchIndex < SEARCH_EVENT_FIXTURE_MESSAGE_KEYS.size();
              searchIndex++) {
            ensureBooking(
                busyCalendar.get(searchIndex),
                busyCalendarWeekStart.plusDays(searchIndex),
                LocalTime.of(18, 0),
                LocalTime.of(18, 45),
                SEARCH_EVENT_FIXTURE_MESSAGE_KEYS.get(searchIndex),
                owner);
          }
          log.info(
              "Ensured {} instruments and {} events for the busy calendar week starting {}",
              BUSY_CALENDAR_INSTRUMENT_COUNT,
              BUSY_CALENDAR_INSTRUMENT_COUNT * BUSY_CALENDAR_EVENTS_PER_INSTRUMENT
                  + SEARCH_EVENT_FIXTURE_COUNT,
              busyCalendarWeekStart);
          return null;
        });

    asUser(
        SYSADMIN_UNAME,
        SYSADMIN_PWD,
        () -> {
          ensureBooking(
              fixtures.bookingAlerts(),
              fixtureDate,
              LocalTime.of(10, 0),
              LocalTime.of(11, 0),
              "bookingFixtures.purposes.bookingAlertsOverlap",
              sysadmin);

          LocalDate maintenanceDate = fixtureDate.plusDays(3);
          schedulingFixtures.ensureEvent(
              fixtures.closedDayIncubator().instrument(),
              fixtures.closedDayIncubator().configuration(),
              maintenanceDate.atTime(10, 0),
              maintenanceDate.atTime(12, 0),
              BookingEventKind.MAINTENANCE,
              inventoryFixtures.message("bookingFixtures.purposes.closedDayMaintenance"),
              sysadmin);
          // Reruns rely on findFirstOverlap skipping both events before createBooking rejects them.
          schedulingFixtures.ensureConfiguration(
              fixtures.closedDayIncubator().instrument(),
              "Europe/Berlin",
              closedDayFixtureSettings(
                  fixtureDate.plusDays(2).getDayOfWeek(), maintenanceDate.getDayOfWeek()),
              sysadmin);
          return null;
        });
  }

  private <T> T asUser(String username, String password, Supplier<T> action) {
    try {
      login(new UsernamePasswordToken(username, password, false));
      return action.get();
    } finally {
      logout();
    }
  }

  private List<Instrument> reloadInstruments(List<Long> instrumentIds) {
    return instrumentIds.stream().map(instrumentDao::get).toList();
  }

  private ConfiguredInstrument configured(
      Long instrumentId,
      String timeZone,
      BookingSchedulingSettings.Patch schedulingSettings,
      User sysadmin) {
    Instrument instrument = instrumentDao.get(instrumentId);
    return new ConfiguredInstrument(
        instrument,
        schedulingFixtures.ensureConfiguration(instrument, timeZone, schedulingSettings, sysadmin));
  }

  private void ensureBooking(
      ConfiguredInstrument fixture,
      LocalDate date,
      LocalTime startTime,
      LocalTime endTime,
      String purposeKey,
      User owner) {
    schedulingFixtures.ensureBooking(
        fixture.instrument(),
        fixture.configuration(),
        date,
        startTime,
        endTime,
        inventoryFixtures.message(purposeKey),
        owner);
  }

  private record FixtureInstruments(
      Instrument confocal,
      Instrument electronMicroscope,
      Instrument massSpectrometer,
      Instrument flowCytometer,
      Instrument noParentCentrifuge,
      Instrument deletedLocationSequencer,
      Instrument bookingAlerts,
      Instrument aucklandPcrCycler,
      Instrument honoluluDiffractometer,
      Instrument kolkataNmrSpectrometer,
      Instrument closedDayIncubator,
      List<Instrument> busyCalendar) {}

  private record FixtureInstrumentIds(
      Long confocal,
      Long electronMicroscope,
      Long massSpectrometer,
      Long flowCytometer,
      Long noParentCentrifuge,
      Long deletedLocationSequencer,
      Long bookingAlerts,
      Long restrictedLocationPlateReader,
      Long aucklandPcrCycler,
      Long honoluluDiffractometer,
      Long kolkataNmrSpectrometer,
      Long closedDayIncubator) {}

  private record FixtureIds(
      Long ownerId,
      Long sysadminId,
      FixtureInstrumentIds instruments,
      List<Long> bookingCardInstrumentIds,
      List<Long> busyCalendarInstrumentIds) {}

  private record ConfiguredInstrument(Instrument instrument, BookingConfiguration configuration) {}

  private record FixtureConfigurations(
      ConfiguredInstrument confocal,
      ConfiguredInstrument electronMicroscope,
      ConfiguredInstrument massSpectrometer,
      ConfiguredInstrument flowCytometer,
      ConfiguredInstrument noParentCentrifuge,
      ConfiguredInstrument deletedLocationSequencer,
      ConfiguredInstrument bookingAlerts,
      ConfiguredInstrument restrictedLocationPlateReader,
      ConfiguredInstrument aucklandPcrCycler,
      ConfiguredInstrument honoluluDiffractometer,
      ConfiguredInstrument kolkataNmrSpectrometer,
      ConfiguredInstrument closedDayIncubator,
      List<ConfiguredInstrument> busyCalendar) {}

  /** Returns {@code date} when it is an open weekday, otherwise the next open date after it. */
  static LocalDate firstOpenDayOnOrAfter(LocalDate date, BookingSchedulingSettings settings) {
    for (int offset = 0; offset < 7; offset++) {
      LocalDate candidate = date.plusDays(offset);
      if (settings.effectiveHours(candidate.getDayOfWeek().getValue()).isPresent()) {
        return candidate;
      }
    }
    throw new IllegalArgumentException("Booking fixture settings have no open weekday");
  }

  /**
   * Closes {@code closedDays} on the all-day closed-day incubator. Applied only after both of its
   * events exist, so a booking and a maintenance event sit on days that are now closed.
   */
  static BookingSchedulingSettings.Patch closedDayFixtureSettings(DayOfWeek... closedDays) {
    List<DayOfWeek> closed = List.of(closedDays);
    List<BookingOpeningHoursEntry> openingHours =
        Arrays.stream(DayOfWeek.values())
            .filter(day -> !closed.contains(day))
            .map(day -> new BookingOpeningHoursEntry(day.getValue(), "00:00", "24:00"))
            .toList();
    return new BookingSchedulingSettings.Patch(null, openingHours, null, null, null, null);
  }

  private static List<BookingOpeningHoursEntry> schedule(String start, String end, int... days) {
    return Arrays.stream(days)
        .mapToObj(day -> new BookingOpeningHoursEntry(day, start, end))
        .toList();
  }
}
