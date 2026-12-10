package com.researchspace.repository.spi;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.repository.spi.properties.BooleanRepoProperty;
import com.researchspace.repository.spi.properties.ListRepoProperty;
import com.researchspace.repository.spi.properties.NumberRepoProperty;
import com.researchspace.repository.spi.properties.StringRepoProperty;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

public class TestRepoConfigurerTest {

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
