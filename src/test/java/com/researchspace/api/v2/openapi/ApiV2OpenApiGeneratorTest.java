package com.researchspace.api.v2.openapi;

import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.documentMap;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.objectMap;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.objectMapList;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.operationsMock;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.property;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.schemas;
import static com.researchspace.api.v2.openapi.ApiV2OpenApiTestDocuments.whereSelector;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.researchspace.api.v2.resource.ApiV2ErrorMapping;
import com.researchspace.api.v2.resource.ApiV2ResourceCatalog;
import com.researchspace.api.v2.resource.ApiV2ResourceSpec;
import com.researchspace.api.v2.resource.OpenApiOperationDocumentation;
import com.researchspace.api.v2.resource.ResourceAuditPolicy;
import com.researchspace.api.v2.resource.ResourceOperation;
import com.researchspace.api.v2.resource.ResourceOperations;
import com.researchspace.featureflags.ApiV2FeatureFlagResource;
import com.researchspace.featureflags.FeatureFlagResource;
import com.researchspace.inventory.model.ApiV2ContainerResource;
import com.researchspace.inventory.model.ApiV2InstrumentResource;
import com.researchspace.maintenance.model.ApiV2MaintenanceResource;
import com.researchspace.maintenance.model.ScheduledMaintenance;
import com.researchspace.model.User;
import com.researchspace.model.collection.ApiV2UserResource;
import com.researchspace.model.collection.CollectionDescription;
import com.researchspace.model.collection.CollectionFieldType;
import com.researchspace.model.collection.CollectionFieldTypes;
import com.researchspace.model.collection.CollectionFieldTypes.Constraints;
import com.researchspace.model.collection.Field;
import com.researchspace.model.collection.Relationship;
import com.researchspace.model.collection.RelationshipTarget;
import com.researchspace.model.collection.ResourceReference;
import com.researchspace.model.collection.Sort;
import com.researchspace.model.collection.SplitReferenceBinding;
import com.researchspace.model.inventory.Instrument;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ApiV2OpenApiGeneratorTest {

  private ApiV2OpenApiGenerator generator;

  @BeforeEach
  void setUp() {
    ResourceOperations<ScheduledMaintenance, Long> maintenanceOperations = operationsMock();
    ResourceOperations<User, Long> userOperations = operationsMock();
    @SuppressWarnings("unchecked")
    ResourceOperations<FeatureFlagResource, String> featureFlagOperations =
        mock(ResourceOperations.class);
    ApiV2ResourceSpec<ScheduledMaintenance, Long> maintenance =
        ApiV2ResourceSpec.builder(
                ApiV2MaintenanceResource.DESCRIPTION, maintenanceOperations, Long::valueOf)
            .mutationErrors("create-error", "update-error")
            .expose(EnumSet.range(ResourceOperation.LIST, ResourceOperation.BULK_DELETE))
            .documentation(
                ResourceOperation.LIST,
                OpenApiOperationDocumentation.builder()
                    .summary("Browse maintenance windows")
                    .description("Developer-supplied list documentation.")
                    .tag("Operations")
                    .responseDescription(200, "Documented maintenance page.")
                    .extension("x-rspace-audience", "operators")
                    .build())
            .errorMappings(
                ResourceOperation.CREATE,
                List.of(
                    ApiV2ErrorMapping.forException(ExampleConflictException.class)
                        .status(HttpStatus.CONFLICT)
                        .documentedError("errors.example.conflict", "The resource conflicts.")
                        .build(),
                    ApiV2ErrorMapping.forException(SecondConflictException.class)
                        .status(HttpStatus.CONFLICT)
                        .documentedError(
                            "errors.example.second-conflict", "The resource has another conflict.")
                        .build()))
            .build();
    ApiV2ResourceSpec<User, Long> users =
        ApiV2ResourceSpec.builder(ApiV2UserResource.DESCRIPTION, userOperations, Long::valueOf)
            .mutationErrors("create-error", "update-error")
            .audit(ResourceAuditPolicy.standard(userOperations))
            .build();
    ApiV2ResourceSpec<FeatureFlagResource, String> featureFlags =
        ApiV2ResourceSpec.builder(
                ApiV2FeatureFlagResource.DESCRIPTION, featureFlagOperations, Function.identity())
            .mutationErrors("create-error", "update-error")
            .expose(EnumSet.of(ResourceOperation.LIST, ResourceOperation.READ))
            .build();
    ApiV2ResourceSpec<Instrument, Long> instruments =
        ApiV2ResourceSpec.builder(
                ApiV2InstrumentResource.DESCRIPTION, operationsMock(), Long::valueOf)
            .mutationErrors("create-error", "update-error")
            .expose(Set.of())
            .build();
    generator =
        new ApiV2OpenApiGenerator(
            new ApiV2ResourceCatalog(
                List.of(
                    maintenance,
                    users,
                    featureFlags,
                    instruments,
                    ApiV2ResourceSpec.builder(
                            ApiV2ContainerResource.DESCRIPTION, operationsMock(), Long::valueOf)
                        .mutationErrors("create-error", "update-error")
                        .expose(Set.of())
                        .build())),
            ApiV2OpenApiTestText.english(),
            "Test API",
            "2.0.0");
  }

  private static final class ExampleConflictException extends RuntimeException {}

  private static final class SecondConflictException extends RuntimeException {}

  private record MultiTargetFilterFixture(Long id) {}

  @Test
  void generatesConcretePathsForExposedOperations() {
    Map<String, Object> document = document();
    Map<String, Object> paths = objectMap(document.get("paths"));

    assertEquals("3.1.0", document.get("openapi"));
    assertTrue(paths.containsKey("/api/v2/maintenances"));
    assertTrue(paths.containsKey("/api/v2/maintenances/count"));
    assertTrue(paths.containsKey("/api/v2/maintenances/bulk"));
    assertTrue(paths.containsKey("/api/v2/maintenances/{id}"));
    assertFalse(paths.containsKey("/api/v2/maintenances/{id}/audit"));
    assertFalse(paths.containsKey("/api/v2/{resource}"));
    assertFalse(paths.containsKey("/api/v2/instruments"));

    Map<String, Object> securitySchemes =
        objectMap(objectMap(document.get("components")).get("securitySchemes"));
    assertEquals(Set.of("apiKey", "bearerAuth", "browserSession"), securitySchemes.keySet());

    Map<String, Object> users = objectMap(paths.get("/api/v2/users"));
    assertTrue(users.containsKey("get"));
    assertTrue(users.containsKey("post"));
    assertTrue(users.containsKey("patch"));
    assertTrue(users.containsKey("delete"));

    Map<String, Object> schemas = schemas(document);
    assertTrue(schemas.containsKey("InstrumentsRead"));
    assertTrue(schemas.containsKey("InstrumentsReference"));
    // Instruments expose no write operation, so no write schema is published for them.
    assertFalse(schemas.containsKey("InstrumentsCreate"));
  }

  @Test
  void documentsInstrumentParentAsAContainerRelationship() {
    Map<String, Object> properties =
        objectMap(objectMap(schemas(document()).get("InstrumentsRead")).get("properties"));
    assertTrue(properties.containsKey("parentContainer"));
  }

  @Test
  void generatesOperationSpecificSchemasSecurityAndQueryMetadata() {
    Map<String, Object> document = document();
    Map<String, Object> paths = objectMap(document.get("paths"));
    Map<String, Object> collection = objectMap(paths.get("/api/v2/maintenances"));
    Map<String, Object> list = objectMap(collection.get("get"));
    Map<String, Object> create = objectMap(collection.get("post"));
    Map<String, Object> bulkCreate =
        objectMap(objectMap(paths.get("/api/v2/maintenances/bulk")).get("post"));

    assertEquals(List.of(), list.get("security"));
    assertEquals(2, ((List<?>) create.get("security")).size());
    assertEquals("createManyMaintenances", bulkCreate.get("operationId"));
    assertTrue(objectMap(bulkCreate.get("responses")).containsKey("201"));
    Map<String, Object> conflict = objectMap(objectMap(create.get("responses")).get("409"));
    assertEquals(
        "The resource conflicts. The resource has another conflict.", conflict.get("description"));
    Map<String, Object> conflictMedia =
        objectMap(objectMap(conflict.get("content")).get("application/problem+json"));
    Map<String, Object> conflictExamples = objectMap(conflictMedia.get("examples"));
    assertEquals(
        Set.of("errors.example.conflict", "errors.example.second-conflict"),
        conflictExamples.keySet());
    assertEquals(
        "errors.example.conflict",
        objectMap(objectMap(conflictExamples.get("errors.example.conflict")).get("value"))
            .get("code"));
    Map<String, Object> bulkRequestSchema =
        objectMap(
            objectMap(
                    objectMap(objectMap(bulkCreate.get("requestBody")).get("content"))
                        .get("application/json"))
                .get("schema"));
    assertEquals(List.of("docs"), bulkRequestSchema.get("required"));
    assertEquals(false, bulkRequestSchema.get("additionalProperties"));
    Map<String, Object> docs =
        objectMap(objectMap(bulkRequestSchema.get("properties")).get("docs"));
    assertEquals(1, docs.get("minItems"));
    assertEquals(
        "#/components/schemas/MaintenancesCreate", objectMap(docs.get("items")).get("$ref"));
    assertNotNull(list.get("x-rspace-access"));
    assertEquals("Browse maintenance windows", list.get("summary"));
    assertEquals("Developer-supplied list documentation.", list.get("description"));
    assertEquals(List.of("Operations"), list.get("tags"));
    assertEquals("operators", list.get("x-rspace-audience"));

    List<Map<String, Object>> parameters = objectMapList(list.get("parameters"));
    Map<String, Object> where =
        parameters.stream()
            .filter(parameter -> parameter.get("name").equals("where"))
            .findFirst()
            .orElseThrow();
    Map<String, Object> filter = objectMap(where.get("x-rspace-filter"));
    assertEquals(32768, objectMap(where.get("schema")).get("maxLength"));
    assertEquals(50, filter.get("maximumComparisons"));
    assertEquals(10, filter.get("maximumLikeComparisons"));
    assertEquals(1000, filter.get("maximumArguments"));
    assertTrue(objectMap(filter.get("selectors")).containsKey("message"));
    assertFalse(objectMap(filter.get("selectors")).containsKey("canUserLoginNow"));
    Map<String, Object> messageFilter =
        objectMap(objectMap(filter.get("selectors")).get("message"));
    assertTrue(((List<?>) messageFilter.get("operators")).contains("=like="));
    assertFalse(((List<?>) messageFilter.get("operators")).contains("LIKE"));

    Map<String, Object> sort =
        parameters.stream()
            .filter(parameter -> parameter.get("name").equals("sort"))
            .findFirst()
            .orElseThrow();
    assertEquals(List.of("startDate", "id"), objectMap(sort.get("x-rspace-sort")).get("default"));
    assertFalse(
        ((List<?>) objectMap(sort.get("x-rspace-sort")).get("fields")).contains("canUserLoginNow"));
    assertEquals(
        1, parameters.stream().filter(parameter -> parameter.get("name").equals("fields")).count());

    Map<String, Object> schemas = schemas(document);
    Map<String, Object> readProperties =
        objectMap(objectMap(schemas.get("MaintenancesRead")).get("properties"));
    Map<String, Object> createProperties =
        objectMap(objectMap(schemas.get("MaintenancesCreate")).get("properties"));
    assertTrue(readProperties.containsKey("id"));
    assertTrue(readProperties.containsKey("canUserLoginNow"));
    assertFalse(createProperties.containsKey("id"));
    assertFalse(createProperties.containsKey("canUserLoginNow"));
    assertFalse(readProperties.containsKey("property"));
    assertTrue(schemas.containsKey("ApiV2Problem"));
    // No ApiV2BulkError: bulk operations are atomic, so a per-document error list was always empty
    // and only ever produced dead branches in a generated client.
    assertFalse(schemas.containsKey("ApiV2BulkError"));
    assertTrue(schemas.containsKey("ApiV2AuditEvent"));
    assertEquals(
        "Stable maintenance identifier.", objectMap(readProperties.get("id")).get("description"));
    assertEquals(42L, objectMap(readProperties.get("id")).get("example"));
    assertEquals(List.of(43L), objectMap(readProperties.get("id")).get("examples"));

    Map<String, Object> userProperties =
        objectMap(objectMap(schemas.get("UsersRead")).get("properties"));
    assertEquals("idn-email", objectMap(userProperties.get("email")).get("format"));
    assertTrue(userProperties.containsKey("createdAt"));
    assertFalse(userProperties.containsKey("updatedBy"));
    assertTrue((Boolean) objectMap(userProperties.get("createdAt")).get("readOnly"));
    assertFalse(readProperties.containsKey("createdAt"));

    Map<String, Object> components = objectMap(document.get("components"));
    Map<String, Object> badRequest =
        objectMap(objectMap(components.get("responses")).get("BadRequest"));
    Map<String, Object> problemMedia =
        objectMap(objectMap(badRequest.get("content")).get("application/problem+json"));
    Map<String, Object> example = objectMap(problemMedia.get("example"));
    assertEquals(List.of("title", "status", "code"), example.keySet().stream().toList());
    assertTrue(objectMap(components.get("headers")).containsKey("RateLimitRemaining"));
  }

  @Test
  void publishesPickersOnlyForSingleTargetRelationshipsWithGlobalIds() {
    Map<String, Object> document = multiTargetDocument();
    Map<String, Object> paths = objectMap(document.get("paths"));
    Map<String, Object> list = objectMap(objectMap(paths.get("/api/v2/multi-targets")).get("get"));
    Map<String, Object> where =
        objectMapList(list.get("parameters")).stream()
            .filter(parameter -> parameter.get("name").equals("where"))
            .findFirst()
            .orElseThrow();
    Map<String, Object> selectors =
        objectMap(objectMap(where.get("x-rspace-filter")).get("selectors"));

    assertTrue(selectors.containsKey("target"));
    assertFalse(objectMap(selectors.get("target")).containsKey("picker"));
    assertTrue(selectors.containsKey("target.value"));
    assertTrue(selectors.containsKey("target.relationTo"));
  }

  @Test
  void documentsDailyAuditSnapshotContract() {
    Map<String, Object> document = document();
    Map<String, Object> paths = objectMap(document.get("paths"));
    Map<String, Object> audit =
        objectMap(objectMap(paths.get("/api/v2/users/{id}/audit")).get("get"));
    assertEquals("listUserAuditEvents", audit.get("operationId"));
    assertEquals(2, ((List<?>) audit.get("security")).size());
    assertTrue(objectMap(audit.get("responses")).containsKey("404"));
    List<Map<String, Object>> auditParameters = objectMapList(audit.get("parameters"));
    assertEquals(
        List.of("id", "start", "end", "q", "actions"),
        auditParameters.stream().map(parameter -> parameter.get("name")).toList());
    Map<String, Object> auditResponses = objectMap(audit.get("responses"));
    assertEquals(
        List.of("200", "400", "401", "403", "404", "406", "429", "500", "503"),
        auditResponses.keySet().stream().toList());
    Map<String, Object> auditPage =
        objectMap(
            objectMap(objectMap(auditResponses.get("200")).get("content")).get("application/json"));
    Map<String, Object> auditPageSchema = objectMap(auditPage.get("schema"));
    assertFalse(((List<?>) auditPageSchema.get("required")).contains("totalDocs"));
    assertEquals(
        Set.of("docs", "limit", "truncated", "start", "endExclusive"),
        Set.copyOf((List<?>) auditPageSchema.get("required")));
    assertTrue(String.valueOf(audit.get("description")).contains("half-open"));
  }

  @Test
  void publishesEnumsFromTheirEnforcingSource() {
    Map<String, Object> document = document();
    Map<String, Object> schemas = schemas(document);
    assertEquals(
        List.of("DEFAULT", "DATABASE", "USER_OVERRIDE", "PROPERTIES_FILE"),
        property(schemas, "FeatureFlagsRead", "source").get("enum"));
    assertFalse(
        whereSelector(document, "/api/v2/feature-flags", "source").containsKey("enum"),
        "allowed String values are not enforced on where literals");
  }

  @Test
  void publishesWriteConstraintsOnBodiesButNotOnFilters() {
    CollectionDescription<Widget> widgets =
        new CollectionDescription<>(
            "widgets",
            Widget.class,
            List.of(
                Field.readOnly("id", "id", positiveId(), Widget::id),
                Field.writable(
                    "code",
                    "code",
                    CollectionFieldTypes.constrained(
                        CollectionFieldTypes.text(),
                        new Constraints(null, null, 2, Pattern.compile("^[A-Z]"), null)),
                    Widget::code,
                    (widget, value) -> {}),
                Field.writable(
                        "kind",
                        "kind",
                        CollectionFieldTypes.constrained(
                            CollectionFieldTypes.text(),
                            new Constraints(null, null, null, null, List.of("A1", "B2"))),
                        Widget::kind,
                        (widget, value) -> {})
                    .allowNull(),
                Field.writable(
                        "phase",
                        "phase",
                        CollectionFieldTypes.enumeration(Phase.class),
                        Widget::phase,
                        (widget, value) -> {})
                    .allowNull(),
                Relationship.polymorphicToOne(
                    "gadget",
                    positiveId(),
                    List.of(new RelationshipTarget<>("gadgets", "GADGET", "GD", Gadget.class)),
                    new SplitReferenceBinding<>(Widget::gadget, "gadgetType", "gadgetId"))),
            "id",
            List.of(new Sort("id", true)));
    CollectionDescription<Gadget> gadgets =
        new CollectionDescription<>(
            "gadgets",
            Gadget.class,
            List.of(Field.readOnly("id", "id", positiveId(), Gadget::id)),
            "id",
            List.of(new Sort("id", true)));
    ResourceOperations<Widget, Long> widgetOperations = operationsMock();
    Map<String, Object> document =
        documentMap(
            new ApiV2OpenApiGenerator(
                    new ApiV2ResourceCatalog(
                        List.of(
                            ApiV2ResourceSpec.builder(widgets, widgetOperations, Long::valueOf)
                                .mutationErrors("create-error", "update-error")
                                .build(),
                            ApiV2ResourceSpec.builder(gadgets, operationsMock(), Long::valueOf)
                                .mutationErrors("create-error", "update-error")
                                .expose(Set.of())
                                .build())),
                    ApiV2OpenApiTestText.english(),
                    "Test API",
                    "2.0.0")
                .generate());
    Map<String, Object> schemas = schemas(document);

    for (String variant : List.of("Read", "Create", "Update")) {
      assertEquals(2, property(schemas, "Widgets" + variant, "code").get("minLength"), variant);
      assertEquals(
          "^[A-Z]", property(schemas, "Widgets" + variant, "code").get("pattern"), variant);
      assertEquals(
          Arrays.asList("A1", "B2", null),
          property(schemas, "Widgets" + variant, "kind").get("enum"),
          variant);
      assertEquals(
          Arrays.asList("OPEN", "CLOSED", null),
          property(schemas, "Widgets" + variant, "phase").get("enum"),
          variant);
    }
    assertEquals(BigDecimal.ONE, property(schemas, "WidgetsRead", "id").get("minimum"));
    assertEquals(BigDecimal.ONE, property(schemas, "GadgetsRead", "id").get("minimum"));
    assertFalse(property(schemas, "GadgetsReference", "value").containsKey("minimum"));
    assertFalse(whereSelector(document, "/api/v2/widgets", "code").containsKey("pattern"));
    assertFalse(whereSelector(document, "/api/v2/widgets", "kind").containsKey("enum"));
    assertFalse(whereSelector(document, "/api/v2/widgets", "id").containsKey("minimum"));
    assertFalse(whereSelector(document, "/api/v2/widgets", "gadget.value").containsKey("minimum"));
    Map<String, Object> idParameter =
        objectMapList(
                objectMap(
                        objectMap(objectMap(document.get("paths")).get("/api/v2/widgets/{id}"))
                            .get("get"))
                    .get("parameters"))
            .stream()
            .filter(parameter -> parameter.get("name").equals("id"))
            .findFirst()
            .orElseThrow();
    assertFalse(objectMap(idParameter.get("schema")).containsKey("minimum"));
    for (String variant : List.of("Read", "Create", "Update")) {
      assertFalse(
          String.valueOf(property(schemas, "Widgets" + variant, "gadget")).contains("minimum"),
          "relationship values carry no write constraints");
    }
  }

  private static CollectionFieldType<Long> positiveId() {
    return CollectionFieldTypes.constrained(
        CollectionFieldTypes.longNumber(), new Constraints(BigDecimal.ONE, null, null, null, null));
  }

  private enum Phase {
    OPEN,
    CLOSED
  }

  private record Widget(
      Long id, String code, String kind, Phase phase, ResourceReference<String, Long> gadget) {}

  private record Gadget(Long id) {}

  private Map<String, Object> document() {
    return documentMap(generator.generate());
  }

  private static Map<String, Object> multiTargetDocument() {
    Relationship<MultiTargetFilterFixture> target =
        Relationship.polymorphicToOne(
            "target",
            CollectionFieldTypes.longNumber(),
            List.of(
                new RelationshipTarget<>("instruments", "instrument", "IN", Instrument.class),
                new RelationshipTarget<>("users", "user", "US", User.class)),
            new SplitReferenceBinding<MultiTargetFilterFixture, String, Long>(
                ignored -> null, "target.type", "target.id"));
    CollectionDescription<MultiTargetFilterFixture> description =
        new CollectionDescription<>(
            "multi-targets",
            MultiTargetFilterFixture.class,
            List.of(
                Field.readOnly(
                    "id", "id", CollectionFieldTypes.longNumber(), MultiTargetFilterFixture::id),
                target),
            "id",
            List.of(new Sort("id", true)));
    ApiV2ResourceSpec<MultiTargetFilterFixture, Long> spec =
        ApiV2ResourceSpec.builder(description, operationsMock(), Long::valueOf)
            .mutationErrors("create-error", "update-error")
            .build();
    ApiV2ResourceCatalog catalog =
        new ApiV2ResourceCatalog(
            List.of(
                spec,
                ApiV2ResourceSpec.builder(
                        ApiV2InstrumentResource.DESCRIPTION, operationsMock(), Long::valueOf)
                    .mutationErrors("create-error", "update-error")
                    .build(),
                ApiV2ResourceSpec.builder(
                        ApiV2UserResource.DESCRIPTION, operationsMock(), Long::valueOf)
                    .mutationErrors("create-error", "update-error")
                    .build(),
                ApiV2ResourceSpec.builder(
                        ApiV2ContainerResource.DESCRIPTION, operationsMock(), Long::valueOf)
                    .mutationErrors("create-error", "update-error")
                    .build()));
    return documentMap(
        new ApiV2OpenApiGenerator(catalog, ApiV2OpenApiTestText.english(), "Test API", "2.0.0")
            .generate());
  }
}
