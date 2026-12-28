package com.researchspace.booking.api.v2;

import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.documentMap;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.objectMap;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.objectMapList;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.operationsMock;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.property;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.schemas;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.where;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.whereSelector;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.researchspace.api.v2.controller.ApiV2Problem;
import com.researchspace.api.v2.openapi.ApiV2OpenApiGenerator;
import com.researchspace.api.v2.openapi.ApiV2OpenApiTestText;
import com.researchspace.api.v2.resource.ApiV2ResourceCatalog;
import com.researchspace.api.v2.resource.ApiV2ResourceSpec;
import com.researchspace.api.v2.resource.DeletePolicy;
import com.researchspace.api.v2.resource.IdempotencyPolicy;
import com.researchspace.api.v2.resource.MutationPolicy;
import com.researchspace.api.v2.resource.OpenApiOperationDocumentation;
import com.researchspace.api.v2.resource.ResourceAccessSpec;
import com.researchspace.api.v2.resource.ResourceOperation;
import com.researchspace.api.v2.resource.ResourceOperations;
import com.researchspace.api.v2.resource.VersionPolicy;
import com.researchspace.inventory.model.ApiV2ContainerResource;
import com.researchspace.inventory.model.ApiV2InstrumentResource;
import com.researchspace.model.booking.ApiV2BookingConfigurationResource;
import com.researchspace.model.booking.ApiV2TimeSlotBookingResource;
import com.researchspace.model.booking.BookingConfiguration;
import com.researchspace.model.booking.BookingOpeningHoursCodec;
import com.researchspace.model.booking.TimeSlotBooking;
import com.researchspace.model.collection.ApiV2UserResource;
import com.researchspace.service.resourceaccess.ProtectedResourceAccess;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The Booking resources' generated OpenAPI schemas, filters and operations. */
class BookingOpenApiSchemaTest {

  @Test
  void documentsAccessOnlyForRegisteredProtectedResources() {
    Map<String, Object> document = document();
    Map<String, Object> paths = objectMap(document.get("paths"));
    String accessPath = "/api/v2/booking-configurations/{id}/access";

    assertEquals(Set.of("get", "put"), objectMap(paths.get(accessPath)).keySet());
    assertTrue(paths.containsKey(accessPath + "/me"));
    assertTrue(paths.containsKey(accessPath + "/grantees"));
    assertFalse(paths.containsKey("/api/v2/users/{id}/access"));

    Map<String, Object> schemas = schemas(document);
    assertTrue(schemas.containsKey("ResourceAccessDocument"));
    Map<String, Object> accessDocument = objectMap(schemas.get("ResourceAccessDocument"));
    assertEquals(
        "boolean",
        objectMap(objectMap(accessDocument.get("properties")).get("inherited")).get("type"));
    assertTrue(schemas.containsKey("ResourceAccessReplacement"));
    Map<String, Object> readProperties =
        objectMap(objectMap(schemas.get("BookingConfigurationsRead")).get("properties"));
    assertEquals(
        "#/components/schemas/BookingConfigurationCapabilities",
        objectMap(readProperties.get("capabilities")).get("$ref"));
    assertEquals(
        "#/components/schemas/DeclaredResourceRoleSource",
        objectMap(objectMap(readProperties.get("roleSources")).get("items")).get("$ref"));
    Map<String, Object> openingHours = objectMap(readProperties.get("openingHours"));
    assertEquals("array", openingHours.get("type"));
    Map<String, Object> updateProperties =
        objectMap(objectMap(schemas.get("BookingConfigurationsUpdate")).get("properties"));
    Map<String, Object> hours = objectMap(updateProperties.get("openingHours"));
    assertEquals(1, hours.get("minItems"));
    assertEquals(7, hours.get("maxItems"));
    assertEquals(
        "#/components/schemas/BookingOpeningHoursEntry", objectMap(hours.get("items")).get("$ref"));
    Map<String, Object> item = objectMap(schemas.get("BookingOpeningHoursEntry"));
    assertEquals(Set.of("dayOfWeek", "start", "end"), Set.copyOf((List<?>) item.get("required")));
    assertTrue(objectMap(item.get("properties")).containsKey("dayOfWeek"));
    for (String legacy : List.of("openingStart", "openingEnd", "openDays", "openingExceptions")) {
      assertFalse(readProperties.containsKey(legacy));
      assertFalse(updateProperties.containsKey(legacy));
    }
  }

  @Test
  void publishesIndependentBookingHoursAndDeclaredRoleSourceChildren() {
    Map<String, Object> schemas = schemas(document());
    for (String variant : List.of("Read", "Create", "Update")) {
      Map<String, Object> properties =
          objectMap(objectMap(schemas.get("BookingConfigurations" + variant)).get("properties"));
      assertFalse(properties.containsKey("openingStart"));
      assertFalse(properties.containsKey("openingEnd"));
      Map<String, Object> hours = objectMap(properties.get("openingHours"));
      assertEquals("array", hours.get("type"), variant);
      assertEquals(1, hours.get("minItems"), variant);
      assertEquals(7, hours.get("maxItems"), variant);
      Map<String, Object> row = objectMap(hours.get("items"));
      String rowComponent =
          variant.equals("Read") ? "DeclaredBookingOpeningHoursEntry" : "BookingOpeningHoursEntry";
      assertEquals("#/components/schemas/" + rowComponent, row.get("$ref"), variant);
      row = objectMap(schemas.get(rowComponent));
      if (variant.equals("Read")) {
        assertEquals(false, row.get("additionalProperties"), variant);
      }
      Map<String, Object> children = objectMap(row.get("properties"));
      assertEquals(Set.of("dayOfWeek", "start", "end"), children.keySet(), variant);
      assertEquals("integer", objectMap(children.get("dayOfWeek")).get("type"), variant);
      assertEquals(BigDecimal.ONE, objectMap(children.get("dayOfWeek")).get("minimum"), variant);
      assertEquals(
          BigDecimal.valueOf(7), objectMap(children.get("dayOfWeek")).get("maximum"), variant);
      assertEquals(
          BookingOpeningHoursCodec.WALL_TIME_PATTERN,
          objectMap(children.get("start")).get("pattern"),
          variant);
      assertEquals(
          BookingOpeningHoursCodec.CLOSING_TIME_PATTERN,
          objectMap(children.get("end")).get("pattern"),
          variant);
      if (!variant.equals("Read")) {
        assertEquals(
            Set.of("dayOfWeek", "start", "end"),
            Set.copyOf((List<?>) row.get("required")),
            variant);
      }
    }

    Map<String, Object> roleSource = objectMap(schemas.get("DeclaredResourceRoleSource"));
    assertEquals(false, roleSource.get("additionalProperties"));
    Map<String, Object> children = objectMap(roleSource.get("properties"));
    assertEquals(Set.of("kind", "role", "grantee"), children.keySet());
    Map<String, Object> grantee = objectMap(children.get("grantee"));
    assertEquals(false, grantee.get("additionalProperties"));
    Map<String, Object> granteeChildren = objectMap(grantee.get("properties"));
    assertEquals(Set.of("kind", "key", "id", "name"), granteeChildren.keySet());
    assertEquals(List.of("integer", "string"), objectMap(granteeChildren.get("id")).get("type"));
  }

  @Test
  void documentsVersionedArchiveAndExplicitPermanentDelete() {
    Map<String, Object> paths = objectMap(document().get("paths"));
    Map<String, Object> delete =
        objectMap(objectMap(paths.get("/api/v2/booking-configurations/{id}")).get("delete"));
    List<Map<String, Object>> parameters = objectMapList(delete.get("parameters"));

    assertEquals("Archive one booking-configurations", delete.get("summary"));
    assertTrue(
        parameters.stream()
            .anyMatch(
                parameter ->
                    parameter.get("name").equals("If-Match")
                        && parameter.get("in").equals("header")
                        && parameter.get("required").equals(true)));
    Map<String, Object> permanent =
        parameters.stream()
            .filter(parameter -> parameter.get("name").equals("permanent"))
            .findFirst()
            .orElseThrow();
    assertEquals(false, objectMap(permanent.get("schema")).get("default"));
    assertTrue(objectMap(delete.get("responses")).containsKey("204"));

    Map<String, Object> bulkDelete =
        objectMap(objectMap(paths.get("/api/v2/booking-configurations")).get("delete"));
    assertEquals("Archive matching booking-configurations", bulkDelete.get("summary"));
    assertFalse(
        objectMapList(bulkDelete.get("parameters")).stream()
            .anyMatch(parameter -> parameter.get("name").equals("permanent")));
  }

  @Test
  void generatesBookingSchemasAndQueryMetadata() {
    Map<String, Object> document = document();
    Map<String, Object> paths = objectMap(document.get("paths"));
    Map<String, Object> bookingList =
        objectMap(objectMap(paths.get("/api/v2/booking-configurations")).get("get"));
    Map<String, Object> bookingWhere =
        objectMapList(bookingList.get("parameters")).stream()
            .filter(parameter -> parameter.get("name").equals("where"))
            .findFirst()
            .orElseThrow();
    Map<String, Object> bookingSelectors =
        objectMap(objectMap(bookingWhere.get("x-rspace-filter")).get("selectors"));
    String bookingWhereDescription = (String) bookingWhere.get("description");
    assertTrue(bookingWhereDescription.contains("createdBy.value==me"));
    assertTrue(bookingWhereDescription.contains("authenticated effective subject"));
    assertTrue(bookingSelectors.containsKey("target.name"));
    assertTrue(bookingSelectors.containsKey("target.deleted"));
    assertEquals(List.of("=="), objectMap(bookingSelectors.get("target.deleted")).get("operators"));
    assertTrue(bookingSelectors.containsKey("createdBy.username"));
    assertTrue(bookingSelectors.containsKey("updatedBy.username"));
    assertFalse(bookingSelectors.containsKey("createdBy"));
    assertTrue(bookingSelectors.containsKey("createdBy.value"));
    assertTrue(bookingSelectors.containsKey("target.value"));
    assertTrue(bookingSelectors.containsKey("target.relationTo"));
    assertEquals(
        Map.of(
            "resource", "instruments",
            "identity", "globalId",
            "globalIdPrefix", "IN"),
        objectMap(objectMap(bookingSelectors.get("target")).get("picker")));

    assertTrue(
        bookingSelectors
            .keySet()
            .containsAll(List.of("target.id", "target.name", "target.globalId", "target.deleted")));
    Map<String, Object> name = objectMap(bookingSelectors.get("target.name"));
    assertEquals("Name", name.get("title"));
    assertEquals("Booking target", name.get("viaTitle"));
    assertTrue(((List<?>) name.get("operators")).contains("=contains="));
    Map<String, Object> globalId = objectMap(bookingSelectors.get("target.globalId"));
    assertEquals("Global ID", globalId.get("title"));
    assertEquals(List.of(), globalId.get("operators"));
    assertEquals(false, globalId.get("wildcards"));
    assertFalse(objectMap(bookingSelectors.get("target.value")).containsKey("viaTitle"));
    assertFalse(objectMap(bookingSelectors.get("target.relationTo")).containsKey("viaTitle"));

    Map<String, Object> timeSlotBookingList =
        objectMap(objectMap(paths.get("/api/v2/bookings")).get("get"));
    List<Map<String, Object>> timeSlotBookingParameters =
        objectMapList(timeSlotBookingList.get("parameters"));
    Map<String, Object> timeSlotBookingWhere =
        timeSlotBookingParameters.stream()
            .filter(parameter -> parameter.get("name").equals("where"))
            .findFirst()
            .orElseThrow();
    Map<String, Object> timeSlotBookingSelectors =
        objectMap(objectMap(timeSlotBookingWhere.get("x-rspace-filter")).get("selectors"));
    Map<String, Object> requesterValue = objectMap(timeSlotBookingSelectors.get("requester.value"));
    assertEquals("integer", objectMap(requesterValue.get("schema")).get("type"));
    assertTrue(((List<?>) requesterValue.get("operators")).contains("=="));
    Map<String, Object> timeSlotBookingSort =
        timeSlotBookingParameters.stream()
            .filter(parameter -> parameter.get("name").equals("sort"))
            .findFirst()
            .orElseThrow();
    assertFalse(
        ((List<?>) objectMap(timeSlotBookingSort.get("x-rspace-sort")).get("fields"))
            .contains("requester.value"));

    Map<String, Object> schemas = schemas(document);
    Map<String, Object> bookingProperties =
        objectMap(objectMap(schemas.get("BookingConfigurationsCreate")).get("properties"));
    assertTrue(bookingProperties.containsKey("timezone"));
    assertFalse(bookingProperties.containsKey("timeZone"));
    Map<String, Object> target = objectMap(bookingProperties.get("target"));
    assertEquals("Booking target", target.get("title"));
    assertEquals("#/components/schemas/InstrumentsRelationshipInput", target.get("$ref"));
    List<?> createTargetParts =
        (List<?>) objectMap(schemas.get("InstrumentsRelationshipInput")).get("allOf");
    assertTrue(
        objectMap(objectMap(createTargetParts.get(1)).get("properties")).containsKey("globalId"));
    assertFalse(bookingProperties.containsKey("createdAt"));

    Map<String, Object> bookingReadProperties =
        objectMap(objectMap(schemas.get("BookingConfigurationsRead")).get("properties"));
    assertTrue(bookingReadProperties.containsKey("createdAt"));
    assertTrue(bookingReadProperties.containsKey("updatedAt"));
    assertTrue(bookingReadProperties.containsKey("createdBy"));
    assertTrue(bookingReadProperties.containsKey("updatedBy"));
    assertTrue((Boolean) objectMap(bookingReadProperties.get("updatedBy")).get("readOnly"));
    assertTrue(bookingReadProperties.containsKey("timezone"));
    assertFalse(bookingReadProperties.containsKey("timeZone"));
    List<?> nullableTargetOutput =
        (List<?>) objectMap(bookingReadProperties.get("target")).get("anyOf");
    assertEquals("null", objectMap(nullableTargetOutput.get(1)).get("type"));
    assertEquals(
        "#/components/schemas/InstrumentsRelationship",
        objectMap(nullableTargetOutput.get(0)).get("$ref"));
    List<?> targetOutputVariants =
        (List<?>) objectMap(schemas.get("InstrumentsRelationship")).get("oneOf");
    Map<String, Object> targetReference = objectMap(targetOutputVariants.get(0));
    List<?> targetReferenceParts = (List<?>) targetReference.get("allOf");
    assertEquals(
        "#/components/schemas/InstrumentsReference",
        objectMap(targetReferenceParts.get(0)).get("$ref"));
    Map<String, Object> targetReferenceProperties =
        objectMap(objectMap(targetReferenceParts.get(1)).get("properties"));
    assertEquals("string", objectMap(targetReferenceProperties.get("globalId")).get("type"));
    assertEquals("^IN\\d+$", objectMap(targetReferenceProperties.get("globalId")).get("pattern"));
    Map<String, Object> instrumentReferenceProperties =
        objectMap(objectMap(schemas.get("InstrumentsReference")).get("properties"));
    assertEquals("integer", objectMap(instrumentReferenceProperties.get("value")).get("type"));

    Map<String, Object> timeSlotBookingReadProperties =
        objectMap(objectMap(schemas.get("BookingsRead")).get("properties"));
    assertTrue(timeSlotBookingReadProperties.containsKey("requester"));
    assertFalse(timeSlotBookingReadProperties.containsKey("requesterId"));

    Map<String, Object> bookingUpdateProperties =
        objectMap(objectMap(schemas.get("BookingConfigurationsUpdate")).get("properties"));
    assertFalse(bookingUpdateProperties.containsKey("target"));
    assertFalse(bookingUpdateProperties.containsKey("timezone"));
  }

  @Test
  void publishesTheConfigurationStateEnumFromItsEnforcingSource() {
    Map<String, Object> document = document();
    Map<String, Object> schemas = schemas(document);
    List<String> states = List.of("ACTIVE", "ARCHIVED");
    for (String variant : List.of("Read", "Update")) {
      assertEquals(
          "#/components/schemas/BookingConfigurationState",
          property(schemas, "BookingConfigurations" + variant, "state").get("$ref"),
          variant);
    }
    assertEquals(states, objectMap(schemas.get("BookingConfigurationState")).get("enum"));
    assertEquals(
        states, whereSelector(document, "/api/v2/booking-configurations", "state").get("enum"));
  }

  @Test
  void publishesTheLocationFilterAndRequesterRelationship() {
    Map<String, Object> bookings = where(document(), "/api/v2/bookings");
    Map<String, Object> bookingSelectors =
        objectMap(objectMap(bookings.get("x-rspace-filter")).get("selectors"));

    assertTrue(bookingSelectors.containsKey("requester.value"));
    assertFalse(bookingSelectors.containsKey("requesterId"));
    // Bookings render the readable location too, and filter by it with the same picker.
    assertEquals(
        "containers",
        objectMap(objectMap(bookingSelectors.get("location")).get("picker")).get("resource"));

    Map<String, Object> configurations = where(document(), "/api/v2/booking-configurations");
    Map<String, Object> configurationSelectors =
        objectMap(objectMap(configurations.get("x-rspace-filter")).get("selectors"));

    assertEquals(
        Map.of("resource", "containers", "identity", "globalId", "globalIdPrefix", "IC"),
        objectMap(configurationSelectors.get("location")).get("picker"));
    assertTrue(configurationSelectors.containsKey("location.name"));
  }

  @Test
  void generatedFilterMetadataIsDeterministicAndAdditive() {
    Map<String, Object> first = document();
    Map<String, Object> second = document();
    Map<String, Object> paths = objectMap(first.get("paths"));
    Map<String, Object> list =
        objectMap(objectMap(paths.get("/api/v2/booking-configurations")).get("get"));
    Map<String, Object> where =
        objectMapList(list.get("parameters")).stream()
            .filter(parameter -> parameter.get("name").equals("where"))
            .findFirst()
            .orElseThrow();

    assertEquals(first, second);
    assertTrue(objectMap(where.get("x-rspace-filter")).containsKey("maximumComparisons"));
    assertTrue(
        objectMap(objectMap(where.get("x-rspace-filter")).get("selectors"))
            .containsKey("target.name"));
  }

  @Test
  void problemResponsesUseTheExtensibleSharedProblemSchema() {
    Map<String, Object> document = document();
    Map<String, Object> components = schemas(document);
    Map<String, Object> responses =
        objectMap(
            objectMap(
                    objectMap(objectMap(document.get("paths")).get("/api/v2/bookings")).get("post"))
                .get("responses"));
    for (String status : List.of("400", "409")) {
      assertEquals(
          Map.of("$ref", "#/components/schemas/ApiV2Problem"),
          objectMap(
                  objectMap(objectMap(responses.get(status)).get("content"))
                      .get("application/problem+json"))
              .get("schema"));
    }
    assertTrue(
        Boolean.TRUE.equals(objectMap(components.get("ApiV2Problem")).get("additionalProperties")));
    assertFalse(components.containsKey("BookingProblem"));
  }

  private static Map<String, Object> document() {
    ResourceOperations<BookingConfiguration, Long> bookingOperations = operationsMock();
    ResourceOperations<TimeSlotBooking, Long> timeSlotBookingOperations = operationsMock();
    ApiV2ResourceSpec<BookingConfiguration, Long> bookingConfigurations =
        ApiV2ResourceSpec.builder(
                ApiV2BookingConfigurationResource.DESCRIPTION, bookingOperations, Long::valueOf)
            .mutationPolicy(
                new MutationPolicy(
                    VersionPolicy.required(
                        "configurationVersion",
                        "errors.booking.configuration.ifMatchRequired",
                        ResourceOperation.UPDATE,
                        ResourceOperation.DELETE),
                    DeletePolicy.SOFT.withPermanentOption(),
                    IdempotencyPolicy.NONE))
            .mutationErrors("create-error", "update-error")
            .expose(EnumSet.range(ResourceOperation.LIST, ResourceOperation.BULK_DELETE))
            .resourceAccess(new ResourceAccessSpec<>(protectedAccess()))
            .build();
    ApiV2ResourceSpec<TimeSlotBooking, Long> timeSlotBookings =
        ApiV2ResourceSpec.builder(
                ApiV2TimeSlotBookingResource.DESCRIPTION, timeSlotBookingOperations, Long::valueOf)
            .mutationErrors("create-error", "update-error")
            .expose(EnumSet.range(ResourceOperation.LIST, ResourceOperation.BULK_DELETE))
            .documentation(
                ResourceOperation.CREATE,
                OpenApiOperationDocumentation.builder()
                    .problemSchema(400, ApiV2Problem.class)
                    .problemSchema(409, ApiV2Problem.class)
                    .errorResponse(409, "errors.booking.timeSlotBooking.overlap", "Conflict.")
                    .build())
            .build();
    return documentMap(
        new ApiV2OpenApiGenerator(
                new ApiV2ResourceCatalog(
                    List.of(
                        bookingConfigurations,
                        timeSlotBookings,
                        ApiV2ResourceSpec.builder(
                                ApiV2UserResource.DESCRIPTION, operationsMock(), Long::valueOf)
                            .mutationErrors("create-error", "update-error")
                            .build(),
                        ApiV2ResourceSpec.builder(
                                ApiV2InstrumentResource.DESCRIPTION,
                                operationsMock(),
                                Long::valueOf)
                            .mutationErrors("create-error", "update-error")
                            .expose(Set.of())
                            .build(),
                        ApiV2ResourceSpec.builder(
                                ApiV2ContainerResource.DESCRIPTION, operationsMock(), Long::valueOf)
                            .mutationErrors("create-error", "update-error")
                            .expose(Set.of())
                            .build())),
                ApiV2OpenApiTestText.english(),
                "Test API",
                "2.0.0")
            .generate());
  }

  @SuppressWarnings("unchecked")
  private static ProtectedResourceAccess<BookingConfiguration, Long> protectedAccess() {
    return mock(ProtectedResourceAccess.class);
  }
}
