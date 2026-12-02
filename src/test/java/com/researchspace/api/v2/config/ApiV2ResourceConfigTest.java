package com.researchspace.api.v2.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.researchspace.api.v2.auth.ApiV2AuthenticationException;
import com.researchspace.api.v2.controller.ApiV2CrudController;
import com.researchspace.api.v2.openapi.ApiV2OpenApiGenerator;
import com.researchspace.api.v2.openapi.ApiV2OpenApiTestRefs;
import com.researchspace.api.v2.openapi.ApiV2OpenApiTestText;
import com.researchspace.api.v2.query.ApiV2ResourceRequestParser;
import com.researchspace.api.v2.resource.ApiV2EndpointCatalog;
import com.researchspace.api.v2.resource.ApiV2EndpointSpec;
import com.researchspace.api.v2.resource.ApiV2ResourceCatalog;
import com.researchspace.api.v2.resource.ApiV2ResourceSpec;
import com.researchspace.api.v2.resource.ResourceOperations;
import com.researchspace.api.v2.user.UserResourceOperations;
import com.researchspace.booking.api.v2.BookingConfigurationResourceOperations;
import com.researchspace.booking.api.v2.BookingViewerClock;
import com.researchspace.booking.api.v2.TimeSlotBookingResourceOperations;
import com.researchspace.booking.config.BookingResourceAccessConfiguration;
import com.researchspace.booking.config.BookingTimeConfig;
import com.researchspace.booking.service.BookingConfigurationManager;
import com.researchspace.booking.service.BookingConfigurationProtectedResourceAccess;
import com.researchspace.booking.service.BookingConfigurationTargetManager;
import com.researchspace.booking.service.BookingCreateExecutor;
import com.researchspace.booking.service.BookingLocationFilterManager;
import com.researchspace.booking.service.TimeSlotBookingManager;
import com.researchspace.dao.ExtraFieldDao;
import com.researchspace.inventory.api.v2.ContainerResourceOperations;
import com.researchspace.inventory.api.v2.InstrumentResourceOperations;
import com.researchspace.maintenance.api.v2.MaintenanceResourceOperations;
import com.researchspace.maintenance.service.MaintenanceManager;
import com.researchspace.model.User;
import com.researchspace.model.booking.ApiV2BookingConfigurationResource;
import com.researchspace.model.booking.ApiV2TimeSlotBookingResource;
import com.researchspace.model.collection.AccessFunction;
import com.researchspace.model.collection.CollectionDescription;
import com.researchspace.model.collection.CollectionFieldTypes;
import com.researchspace.model.collection.Field;
import com.researchspace.model.collection.ResolvedRuntimeField;
import com.researchspace.model.collection.RuntimeCollectionFields;
import com.researchspace.model.collection.RuntimeFieldBinding;
import com.researchspace.model.collection.RuntimeFieldDefinition;
import com.researchspace.model.collection.RuntimeFieldValueType;
import com.researchspace.model.collection.Sort;
import com.researchspace.model.inventory.field.InventoryEntityField;
import com.researchspace.service.FeatureFlagManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.ResourceMutationManager;
import com.researchspace.service.UserManager;
import com.researchspace.service.inventory.ContainerReadAccess;
import com.researchspace.service.inventory.ContainerReadManager;
import com.researchspace.service.inventory.InstrumentCustomFieldManager;
import com.researchspace.service.inventory.InstrumentEntityApiManager;
import com.researchspace.service.inventory.InstrumentReadAccess;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.service.inventory.RuntimeFieldNamespaces;
import io.swagger.v3.core.util.Json31;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

class ApiV2ResourceConfigTest {

  @Test
  void bookingTargetsResolveTheRegisteredInstrumentRuntimeContract() {
    try (AnnotationConfigApplicationContext context = newContext()) {
      context.register(ApiV2ResourceConfig.class);
      context.refresh();
      ApiV2ResourceCatalog catalog = context.getBean(ApiV2ResourceCatalog.class);
      assertTrue(catalog.find("instruments").isPresent());
      assertEquals(
          List.of("customFields", "extraFields"),
          catalog.runtimeFieldsOf("instruments").stream()
              .map(RuntimeCollectionFields::namespace)
              .toList());
      var field =
          new ResolvedRuntimeField(
              new RuntimeFieldDefinition(
                  "SF1",
                  "customFields.SF1",
                  "Safety level",
                  RuntimeFieldValueType.TEXT,
                  "IT1",
                  "Template",
                  List.of()),
              new RuntimeFieldBinding(
                  InventoryEntityField.class,
                  "instrumentEntity.id",
                  "data",
                  Map.of("templateField.id", 1L)));
      var actor = new User("actor");
      when(context
              .getBean(InstrumentCustomFieldManager.class)
              .resolveAll(Set.of("customFields.SF1"), actor))
          .thenReturn(Map.of("customFields.SF1", field));
      var registration = catalog.find("booking-configurations").orElseThrow();
      var request =
          ApiV2ResourceRequestParser.filtered(
              "target.customFields.SF1==BSL-2",
              registration.description(),
              catalog.registry(),
              registration.runtimeFieldContext(actor));
      assertEquals(field, request.runtime().find("target.customFields.SF1"));
      assertEquals("target", request.runtime().relationshipFor("target.customFields.SF1"));

      var document =
          ApiV2OpenApiTestRefs.dereferenced(
              Json31.mapper()
                  .valueToTree(
                      new ApiV2OpenApiGenerator(
                              catalog, ApiV2OpenApiTestText.english(), "Test", "2")
                          .generate()));
      var bookingList = document.path("paths").path("/api/v2/booking-configurations").path("get");
      var parameters = bookingList.path("parameters");
      var where =
          StreamSupport.stream(parameters.spliterator(), false)
              .filter(parameter -> "where".equals(parameter.path("name").asText()))
              .findFirst()
              .orElseThrow();
      var targetPicker =
          where.path("x-rspace-filter").path("selectors").path("target").path("picker");
      assertEquals("instruments", targetPicker.path("resource").asText());
      assertEquals("globalId", targetPicker.path("identity").asText());
      assertEquals("IN", targetPicker.path("globalIdPrefix").asText());

      var runtimeFields = where.path("x-rspace-runtime-fields");
      var targetCustomFields =
          StreamSupport.stream(runtimeFields.spliterator(), false)
              .filter(
                  namespaceMetadata ->
                      "target.customFields".equals(namespaceMetadata.path("namespace").asText()))
              .findFirst()
              .orElseThrow();
      assertEquals("instruments", targetCustomFields.path("viaResource").asText());
      assertEquals(
          "/api/v2/instruments/fields/customFields", targetCustomFields.path("catalog").asText());
      assertEquals(
          "/api/v2/instruments/fields/extraFields",
          StreamSupport.stream(runtimeFields.spliterator(), false)
              .filter(
                  namespaceMetadata ->
                      "target.extraFields".equals(namespaceMetadata.path("namespace").asText()))
              .findFirst()
              .orElseThrow()
              .path("catalog")
              .asText());
    }
  }

  @Test
  void endpointCatalogCollectsContributedSpecs() throws Exception {
    try (AnnotationConfigApplicationContext context = newContext()) {
      context.registerBean(
          ApiV2EndpointSpec.class,
          () -> new ApiV2EndpointSpec(Object.class, AccessFunction.anyone()));
      context.register(ApiV2ResourceConfig.class);
      context.refresh();
      var endpoint = new HandlerMethod(new Object(), Object.class.getMethod("toString"));
      assertTrue(context.getBean(ApiV2EndpointCatalog.class).isPublic(endpoint));
    }
  }

  @Test
  void genericMutationsRequireAuthenticationBeforeRequestBodyBinding() {
    ApiV2EndpointCatalog endpoints = new ApiV2ResourceConfig().apiV2EndpointCatalog(List.of());
    ApiV2CrudController controller = new ApiV2CrudController(mock(ApiV2ResourceCatalog.class));
    HandlerMethod create = handler(controller, "createWithKey");
    HandlerMethod list = handler(controller, "list");
    MockHttpServletRequest post = new MockHttpServletRequest("POST", "/api/v2/maintenances");
    MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/v2/maintenances");

    assertThrows(ApiV2AuthenticationException.class, () -> endpoints.authorize(post, create, null));
    assertDoesNotThrow(() -> endpoints.authorize(get, list, null));
  }

  @Test
  void wiresRegistrationsIntoTheGenericController() {
    try (AnnotationConfigApplicationContext context = newContext()) {
      context.register(ApiV2ResourceConfig.class, ApiV2CrudController.class);
      context.refresh();

      assertTrue(context.containsBean("maintenanceApiV2Resource"));
      assertTrue(context.containsBean("userApiV2Resource"));
      assertTrue(context.containsBean("timeSlotBookingApiV2Resource"));
      assertNotNull(context.getBean(ApiV2CrudController.class));
      assertEquals(
          List.of(
              "booking-configurations",
              "bookings",
              "containers",
              "instruments",
              "maintenances",
              "users"),
          context.getBean(ApiV2ResourceCatalog.class).registry().resources().stream()
              .map(CollectionDescription::resourceName)
              .sorted()
              .toList());
    }
  }

  /**
   * The point of flat aggregation: a resource spec declared in a separate configuration, with no
   * edit to {@link ApiV2ResourceConfig}, reaches both the registry and the generic controller.
   */
  @Test
  @DisplayName("a resource spec declared elsewhere is picked up")
  void aggregatesContributionsFromAnotherConfiguration() {
    try (AnnotationConfigApplicationContext context = newContext()) {
      context.register(
          ApiV2ResourceConfig.class, OtherModuleConfig.class, ApiV2CrudController.class);
      context.refresh();

      ApiV2ResourceCatalog catalog = context.getBean(ApiV2ResourceCatalog.class);
      assertEquals(
          List.of(
              "booking-configurations",
              "bookings",
              "containers",
              "instruments",
              "maintenances",
              "users",
              "widgets"),
          catalog.registry().resources().stream()
              .map(CollectionDescription::resourceName)
              .sorted()
              .toList());
      assertEquals(
          7,
          context.getBeansOfType(ApiV2ResourceSpec.class).size(),
          "the six built-in route specs plus the contributed one");
      assertNotNull(context.getBean(ApiV2CrudController.class));
    }
  }

  @Test
  @DisplayName("a duplicate resource name across modules fails startup")
  void rejectsADuplicateResourceNameAcrossModules() {
    try (AnnotationConfigApplicationContext context = newContext()) {
      context.register(ApiV2ResourceConfig.class, DuplicateMaintenanceConfig.class);

      BeanCreationException thrown = assertThrows(BeanCreationException.class, context::refresh);

      IllegalArgumentException cause =
          assertInstanceOf(
              IllegalArgumentException.class, NestedExceptionUtils.getMostSpecificCause(thrown));
      assertTrue(cause.getMessage().contains("maintenances"), cause.getMessage());
    }
  }

  static AnnotationConfigApplicationContext newContext() {
    AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    context.registerBean("messageSource", MessageSource.class, JsonMessageSource::new);
    context.registerBean(ResourceMutationManager.class, ResourceMutationManager::new);
    context.registerBean(MaintenanceManager.class, () -> mock(MaintenanceManager.class));
    context.registerBean(UserManager.class, () -> mock(UserManager.class));
    context.registerBean(FeatureFlagManager.class, () -> mock(FeatureFlagManager.class));
    context.registerBean(
        BookingConfigurationManager.class, () -> mock(BookingConfigurationManager.class));
    context.registerBean(
        BookingConfigurationProtectedResourceAccess.class,
        () -> mock(BookingConfigurationProtectedResourceAccess.class));
    context.registerBean(
        BookingConfigurationTargetManager.class,
        () -> mock(BookingConfigurationTargetManager.class));
    context.registerBean(TimeSlotBookingManager.class, () -> mock(TimeSlotBookingManager.class));
    context.registerBean(BookingCreateExecutor.class, () -> mock(BookingCreateExecutor.class));
    context.registerBean(BookingViewerClock.class, () -> mock(BookingViewerClock.class));
    context.registerBean(MessageSourceUtils.class, () -> mock(MessageSourceUtils.class));
    context.registerBean(
        BookingLocationFilterManager.class, () -> mock(BookingLocationFilterManager.class));
    context.registerBean(
        InstrumentEntityApiManager.class, () -> mock(InstrumentEntityApiManager.class));
    InstrumentCustomFieldManager customFields = mock(InstrumentCustomFieldManager.class);
    // The generated OpenAPI document reads both from the real manager.
    when(customFields.namespace()).thenReturn(RuntimeFieldNamespaces.CUSTOM_FIELDS);
    when(customFields.projectsThroughRelationship()).thenReturn(true);
    context.registerBean(InstrumentCustomFieldManager.class, () -> customFields);
    context.registerBean(ContainerReadManager.class, () -> mock(ContainerReadManager.class));
    context.registerBean(
        ContainerReadAccess.class,
        () -> new ContainerReadAccess(mock(InventoryPermissionUtils.class)));
    context.register(ContainerResourceOperations.class);
    context.registerBean(ExtraFieldDao.class, () -> mock(ExtraFieldDao.class));
    context.registerBean(
        InstrumentReadAccess.class,
        () -> new InstrumentReadAccess(mock(InventoryPermissionUtils.class)));
    context
        .getBeanFactory()
        .registerSingleton(
            BookingResourceAccessConfiguration.BOOKING_CONFIGURATION_DESCRIPTION,
            ApiV2BookingConfigurationResource.DESCRIPTION);
    context
        .getBeanFactory()
        .registerSingleton(
            BookingResourceAccessConfiguration.TIME_SLOT_BOOKING_DESCRIPTION,
            ApiV2TimeSlotBookingResource.DESCRIPTION);
    context.register(
        BookingTimeConfig.class,
        BookingConfigurationResourceOperations.class,
        TimeSlotBookingResourceOperations.class,
        InstrumentResourceOperations.class,
        MaintenanceResourceOperations.class,
        UserResourceOperations.class);
    return context;
  }

  private static HandlerMethod handler(ApiV2CrudController controller, String methodName) {
    return new HandlerMethod(
        controller,
        Arrays.stream(ApiV2CrudController.class.getDeclaredMethods())
            .filter(method -> method.getName().equals(methodName))
            .findFirst()
            .orElseThrow());
  }

  /**
   * Stands in for a module contributing its own collection.
   *
   * <p>Deliberately NOT {@code @Configuration}. Flat aggregation means any scanned configuration
   * declaring an {@link ApiV2ResourceSpec} bean joins the real catalog — and test classes are on
   * the classpath that {@code applicationContext-service.xml} scans, so annotating these fixtures
   * made every Spring integration context fail to load with "Duplicate resource entity type".
   * Spring still honours the {@code @Bean} methods in lite mode when the class is registered
   * explicitly.
   */
  static class OtherModuleConfig {

    @Bean
    ApiV2ResourceSpec<Widget, Long> widgetApiV2Resource() {
      return ApiV2ResourceSpec.builder(WIDGETS, mock(ResourceOperations.class), Long::valueOf)
          .mutationErrors("errors.api.v2.invalidRequest", "errors.api.v2.invalidRequest")
          .build();
    }
  }

  /**
   * A second description claiming a name the core module already owns. Not scannable; see above.
   */
  static class DuplicateMaintenanceConfig {

    @Bean
    ApiV2ResourceSpec<Widget, Long> clashingResource() {
      CollectionDescription<Widget> description =
          new CollectionDescription<>(
              "maintenances",
              Widget.class,
              List.of(Field.readOnly("id", "id", CollectionFieldTypes.longNumber(), Widget::id)),
              "id",
              List.of(new Sort("id", true)));
      return ApiV2ResourceSpec.builder(description, mock(ResourceOperations.class), Long::valueOf)
          .mutationErrors("errors.api.v2.invalidRequest", "errors.api.v2.invalidRequest")
          .build();
    }
  }

  static final CollectionDescription<Widget> WIDGETS =
      new CollectionDescription<>(
          "widgets",
          Widget.class,
          List.of(Field.readOnly("id", "id", CollectionFieldTypes.longNumber(), Widget::id)),
          "id",
          List.of(new Sort("id", true)));

  record Widget(Long id) {}
}
