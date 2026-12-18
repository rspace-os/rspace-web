package com.researchspace.booking.service;

import static com.researchspace.booking.service.BookingConfigurationManagerTestFixtures.target;
import static com.researchspace.booking.service.TimeSlotBookingActiveUserTest.assertRejected;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;

import com.researchspace.booking.service.BookingConfigurationManager.Create;
import com.researchspace.booking.service.BookingConfigurationManager.Patch;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookableTargetReference;
import com.researchspace.model.booking.BookableTargetType;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingConfigurationState;
import com.researchspace.model.collection.FilterExpression;
import com.researchspace.model.collection.Operator;
import com.researchspace.model.collection.ResourceRequest;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class BookingConfigurationActiveUserTest {

  private final BookingConfigurationManagerTestFixtures fixture =
      new BookingConfigurationManagerTestFixtures();
  private final BookingConfigurationManager manager = fixture.manager;

  @BeforeEach
  void setUp() {
    fixture.setUp();
  }

  @AfterEach
  void closeValidatorFactory() {
    fixture.validator.close();
  }

  static Stream<Arguments> delegatedEntryPoints() {
    ResourceRequest bulk =
        ResourceRequest.unpaged(
            new FilterExpression.Comparison("id", Operator.EQUAL, List.of(42L), false));
    List<Arguments> calls =
        List.of(
            Arguments.of(
                "create",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) ->
                        manager.createConfiguration(
                            new Create(true, "UTC", target(12L)), users[0], users[1])),
            Arguments.of(
                "update",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) ->
                        manager.updateConfiguration(
                            42L, new Patch(true, null), users[0], users[1])),
            Arguments.of(
                "archive",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) -> manager.archiveConfiguration(42L, 0L, users[0], users[1])),
            Arguments.of(
                "bulk update",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) ->
                        manager.updateConfigurations(
                            bulk, new Patch(true, null), users[0], users[1])),
            Arguments.of(
                "bulk state update",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) ->
                        manager.updateConfigurations(
                            bulk,
                            new Patch(null, null, null, BookingConfigurationState.ARCHIVED),
                            users[0],
                            users[1])),
            Arguments.of(
                "bulk archive",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) -> manager.archiveConfigurations(bulk, users[0], users[1])),
            Arguments.of(
                "permanent delete",
                (BiConsumer<BookingConfigurationManager, User[]>)
                    (manager, users) ->
                        manager.permanentlyDeleteConfiguration(42L, 0L, users[0], users[1])));
    return Stream.of(InactiveUserCase.values())
        .flatMap(
            inactive ->
                calls.stream().map(call -> Arguments.of(call.get()[0], inactive, call.get()[1])));
  }

  @ParameterizedTest(name = "{0}: {1}")
  @MethodSource("delegatedEntryPoints")
  void rejectsAnInactiveSubjectOrActorBeforeLocking(
      String name,
      InactiveUserCase inactive,
      BiConsumer<BookingConfigurationManager, User[]> call) {
    User active = fixture.actor;
    assertRejected(inactive, () -> call.accept(manager, new User[] {inactive.user(), active}));
    assertRejected(inactive, () -> call.accept(manager, new User[] {active, inactive.user()}));
    verifyNoInteractions(fixture.dao);
  }

  @Test
  void delegatedCreateSucceedsWithTwoDistinctActiveUsers() {
    User delegate = InactiveUserCase.active(2L);

    BookingConfiguration created =
        manager.createConfiguration(new Create(true, "UTC", target(12L)), fixture.actor, delegate);

    assertEquals(
        new BookableTargetReference(BookableTargetType.INSTRUMENT, 12L), created.getTarget());
  }
}
