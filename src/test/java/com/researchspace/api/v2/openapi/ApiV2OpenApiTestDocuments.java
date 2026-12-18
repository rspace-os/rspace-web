package com.researchspace.api.v2.openapi;

import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.core.type.TypeReference;
import com.researchspace.api.v2.resource.ResourceOperations;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a generated OpenAPI document as plain maps, for tests that assert on its content. */
public final class ApiV2OpenApiTestDocuments {

  private ApiV2OpenApiTestDocuments() {}

  /**
   * The generated document as a map, with its component references (other than schemas) resolved.
   */
  public static Map<String, Object> documentMap(OpenAPI openApi) {
    return Json31.mapper()
        .convertValue(
            ApiV2OpenApiTestRefs.dereferenced(Json31.mapper().valueToTree(openApi)),
            new TypeReference<LinkedHashMap<String, Object>>() {});
  }

  public static Map<String, Object> schemas(Map<String, Object> document) {
    return objectMap(objectMap(document.get("components")).get("schemas"));
  }

  public static Map<String, Object> property(
      Map<String, Object> schemas, String component, String name) {
    return objectMap(objectMap(objectMap(schemas.get(component)).get("properties")).get(name));
  }

  public static Map<String, Object> where(Map<String, Object> document, String path) {
    return objectMapList(
            objectMap(objectMap(objectMap(document.get("paths")).get(path)).get("get"))
                .get("parameters"))
        .stream()
        .filter(parameter -> parameter.get("name").equals("where"))
        .findFirst()
        .orElseThrow();
  }

  public static Map<String, Object> whereSelector(
      Map<String, Object> document, String path, String selector) {
    return objectMap(
        objectMap(
                objectMap(objectMap(where(document, path).get("x-rspace-filter")).get("selectors"))
                    .get(selector))
            .get("schema"));
  }

  public static Map<String, Object> objectMap(Object value) {
    if (!(value instanceof Map<?, ?> map)
        || map.keySet().stream().anyMatch(key -> !(key instanceof String))) {
      throw new AssertionError("Expected an object with string keys");
    }
    Map<String, Object> result = new LinkedHashMap<>();
    map.forEach((key, item) -> result.put((String) key, item));
    return result;
  }

  public static List<Map<String, Object>> objectMapList(Object value) {
    if (!(value instanceof List<?> list)) {
      throw new AssertionError("Expected an array");
    }
    return list.stream().map(ApiV2OpenApiTestDocuments::objectMap).toList();
  }

  @SuppressWarnings("unchecked") // Mockito creates an erased interface mock; ID use is test-owned.
  public static <T> ResourceOperations<T, Long> operationsMock() {
    return (ResourceOperations<T, Long>) mock(ResourceOperations.class);
  }
}
