package com.researchspace.repository.spi;

import static com.researchspace.repository.spi.properties.RepositoryPropertyType.BOOLEAN;
import static com.researchspace.repository.spi.properties.RepositoryPropertyType.LIST;
import static com.researchspace.repository.spi.properties.RepositoryPropertyType.NUMBER;
import static com.researchspace.repository.spi.properties.RepositoryPropertyType.STRING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.repository.spi.properties.BooleanRepoProperty;
import com.researchspace.repository.spi.properties.ListRepoProperty;
import com.researchspace.repository.spi.properties.NumberRepoProperty;
import com.researchspace.repository.spi.properties.RepoProperty;
import com.researchspace.repository.spi.properties.RepositoryPropertyType;
import com.researchspace.repository.spi.properties.StringRepoProperty;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

public class TestRepoConfigurerTest {
  TestRepoConfigurer configurer = new TestRepoConfigurer();

  @BeforeEach
  public void setUp() {
    configurer = new TestRepoConfigurer();
  }

  @AfterEach
  public void tearDown() {}

  @Test
  @DisplayName("Each property has its correct type")
  public void propertyTypes() {
    NumberRepoProperty number = createANumberProperty("any");
    assertTrue(number.isNumberType());
    StringRepoProperty string = createAStringProperty("any");
    assertTrue(string.isStringType());
    BooleanRepoProperty booleanType = createABooleanProperty("any");
    assertTrue(booleanType.isBooleanType());
    ListRepoProperty listType = createAListProperty("any");
    assertTrue(listType.isListType());
  }

  @Test
  public void testGetOtherProperties() {
    configurer.addProperty("number", createANumberProperty("number"));
    configurer.addProperty("string", createAStringProperty("string"));
    configurer.addProperty("boolean", createABooleanProperty("boolean"));
    configurer.addProperty("a choice", createAListProperty("a choice"));

    assertEquals(4, configurer.getOtherProperties().size());
    assertHasPropertyOfType(configurer.getOtherProperties(), BOOLEAN);
    assertHasPropertyOfType(configurer.getOtherProperties(), NUMBER);
    assertHasPropertyOfType(configurer.getOtherProperties(), STRING);
    assertHasPropertyOfType(configurer.getOtherProperties(), LIST);

    assertTrue(
        getPropertyStream().filter(RepoProperty::isBooleanType).findFirst().get().getBoolean());
    assertFalse(
        StringUtils.isBlank(
            getPropertyStream().filter(RepoProperty::isStringType).findFirst().get().getString()));
    assertTrue(
        getPropertyStream().filter(RepoProperty::isNumberType).findFirst().get().getNumber() > 0);
    assertTrue(
        getPropertyStream().filter(RepoProperty::isListType).findFirst().get().getList().size()
            > 0);
  }

  private Stream<RepoProperty> getPropertyStream() {
    return configurer.getOtherProperties().values().stream();
  }

  private void assertHasPropertyOfType(
      Map<String, RepoProperty> props, RepositoryPropertyType type) {
    props.entrySet().stream().anyMatch(entry -> entry.getValue().getType().equals(type));
  }

  private ListRepoProperty createAListProperty(String name) {
    List<String> choices = Arrays.asList("c1", "c2");
    return new ListRepoProperty(name, false, choices);
  }

  private BooleanRepoProperty createABooleanProperty(String name) {
    return new BooleanRepoProperty(name, true, Boolean.TRUE);
  }

  private StringRepoProperty createAStringProperty(String name) {
    return new StringRepoProperty(name, true, "a value");
  }

  private NumberRepoProperty createANumberProperty(String name) {
    return new NumberRepoProperty(name, true, 23);
  }
}
