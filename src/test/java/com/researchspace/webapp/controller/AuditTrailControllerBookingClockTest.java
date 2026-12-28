package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.booking.service.BookingDisplayPreferencesManager;
import com.researchspace.booking.service.BookingDisplayPreferencesManager.ResolvedBookingDisplayPreferences;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditData;
import com.researchspace.model.audittrail.AuditDomain;
import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.model.booking.BookingTimeFormat;
import com.researchspace.model.booking.BookingTimezoneMode;
import com.researchspace.model.dtos.IControllerInputValidator;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import com.researchspace.service.audit.search.AuditTrailHandler;
import com.researchspace.service.audit.search.AuditTrailSearchResult;
import com.researchspace.testutils.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;

@ExtendWith(MockitoExtension.class)
class AuditTrailControllerBookingClockTest {

  private static final String OPENING_HOURS =
      "{\"data\":{\"openingHours\":[{\"dayOfWeek\":1,\"start\":\"09:00\",\"end\":\"17:00\"}]}}";

  @Mock private UserManager userManager;
  @Mock private AuditTrailHandler auditTrailHandler;
  @Mock private BookingDisplayPreferencesManager preferences;
  @Mock private IControllerInputValidator inputValidator;

  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
  private final AuditTrailController controller = new AuditTrailController();
  private final AuditTrailUISearchConfig config = new AuditTrailUISearchConfig();
  private final PaginationCriteria<AuditTrailSearchResult> page =
      PaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class);
  private final User viewer = TestFactory.createAnyUser("viewer");

  @BeforeEach
  void setUp() {
    var decorators = List.of(new BookingAuditResultDecorator(messages, preferences));
    AuditTrailSearchResultCsvGenerator csv = new AuditTrailSearchResultCsvGenerator();
    ReflectionTestUtils.setField(csv, "auditResultDecorators", decorators);
    ReflectionTestUtils.setField(csv, "messages", messages);
    ReflectionTestUtils.setField(controller, "userManager", userManager);
    ReflectionTestUtils.setField(controller, "auditTrailHandler", auditTrailHandler);
    ReflectionTestUtils.setField(controller, "auditResultDecorators", decorators);
    ReflectionTestUtils.setField(controller, "inputValidator", inputValidator);
    ReflectionTestUtils.setField(controller, "messages", messages);
    ReflectionTestUtils.setField(controller, "auditTrailSearchResultCsvGenerator", csv);
    LocaleContextHolder.setLocale(Locale.US);
    when(userManager.getAuthenticatedUserInSession()).thenReturn(viewer);
  }

  @AfterEach
  void resetLocale() {
    LocaleContextHolder.resetLocaleContext();
  }

  @Test
  void documentOnlyPageDoesNotReadTheViewerClock() {
    returns(event(AuditDomain.RECORD));

    controller.search(config, errors(), page);

    verifyNoInteractions(preferences);
  }

  @Test
  void bookingPageReadsTheViewerClockOnce() {
    HistoricData first = event(AuditDomain.BOOKING);
    HistoricData second = event(AuditDomain.BOOKING);
    returns(first, second);
    when(preferences.findWhereAvailable(viewer))
        .thenReturn(Optional.of(preferences(BookingTimeFormat.H24)));

    controller.search(config, errors(), page);

    verify(preferences).findWhereAvailable(viewer);
    assertEquals(details("h23"), first.getDetails());
    assertEquals(details("h23"), second.getDetails());
  }

  @Test
  void bookingPageUsesTheLocaleClockWithoutWarningWhenBookingIsOffForTheViewer() {
    StringAppenderForTestLogging log = decoratorLog();
    HistoricData booking = event(AuditDomain.BOOKING);
    returns(booking);
    when(preferences.findWhereAvailable(viewer)).thenReturn(Optional.empty());

    controller.search(config, errors(), page);

    assertEquals(details(null), booking.getDetails());
    assertEquals("", log.logContents);
  }

  @Test
  void bookingPageWarnsAndUsesTheLocaleClockWhenThePreferenceReadFails() {
    StringAppenderForTestLogging log = decoratorLog();
    HistoricData booking = event(AuditDomain.BOOKING);
    returns(booking);
    when(preferences.findWhereAvailable(viewer)).thenThrow(new IllegalStateException("broken"));

    controller.search(config, errors(), page);

    assertEquals(details(null), booking.getDetails());
    assertThat(log.logContents).contains("Could not read the Booking time format");
  }

  @Test
  void csvKeepsRawTimesWhateverTheViewerClock() throws Exception {
    returns(event(AuditDomain.BOOKING));

    String csv = controller.download(config, errors(), page).getBody();

    assertThat(csv).contains("Monday 09:00–17:00");
    verifyNoInteractions(preferences);
  }

  private static StringAppenderForTestLogging decoratorLog() {
    return CoreTestUtils.configureStringLogger(
        LogManager.getLogger(BookingAuditResultDecorator.class));
  }

  private void returns(HistoricData... events) {
    List<AuditTrailSearchResult> results = new ArrayList<>();
    for (HistoricData event : events) {
      results.add(new AuditTrailSearchResult(event, 1_790_773_200_000L));
    }
    when(auditTrailHandler.searchAuditTrail(config, page, viewer))
        .thenReturn(new SearchResultsImpl<>(results, 0, results.size()));
  }

  private BeanPropertyBindingResult errors() {
    return new BeanPropertyBindingResult(config, "config");
  }

  private String details(String hourCycle) {
    return BookingAuditDetails.format(
        AuditData.fromJson(OPENING_HOURS).getData(), messages, Locale.US, true, hourCycle);
  }

  private static HistoricData event(AuditDomain domain) {
    return new HistoricData(
        domain, AuditAction.WRITE, "Viewer", AuditData.fromJson(OPENING_HOURS), "viewer");
  }

  private static ResolvedBookingDisplayPreferences preferences(BookingTimeFormat format) {
    return new ResolvedBookingDisplayPreferences(
        "08:00", "18:00", BookingTimezoneMode.BROWSER, null, format, "UTC", true);
  }
}
