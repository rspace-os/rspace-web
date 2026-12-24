package com.researchspace.core.util.jsonserialisers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import org.junit.jupiter.api.Test;

class IntegralNumberModuleTest {

  static class Numbers {
    public int primitiveInt;
    public Integer wrapperInt;
    public long primitiveLong;
    public Long wrapperLong;
    public byte primitiveByte;
    public Byte wrapperByte;
    public short primitiveShort;
    public Short wrapperShort;
    public Long[] longArray;
  }

  private final ObjectMapper mapper =
      new ObjectMapper()
          .configure(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS, true)
          .registerModule(new IntegralNumberModule());

  @Test
  void rejectsFractionalValuesForEveryIntegralType() {
    for (String field :
        new String[] {
          "primitiveInt",
          "wrapperInt",
          "primitiveLong",
          "wrapperLong",
          "primitiveByte",
          "wrapperByte",
          "primitiveShort",
          "wrapperShort",
          "longArray"
        }) {
      String value = field.equals("longArray") ? "[1, 2.9]" : "2.9";
      String json = String.format("{\"%s\": %s}", field, value);
      assertThrows(InvalidFormatException.class, () -> mapper.readValue(json, Numbers.class));
    }
  }

  @Test
  void acceptsIntegralValuesWrittenAsFloats() throws Exception {
    Numbers numbers =
        mapper.readValue(
            "{\"primitiveInt\": 1.0, \"wrapperInt\": 2.00, \"primitiveLong\": 3e2,"
                + " \"wrapperLong\": 4.0, \"wrapperByte\": 5.0, \"wrapperShort\": 6.0,"
                + " \"longArray\": [7.0]}",
            Numbers.class);
    assertEquals(1, numbers.primitiveInt);
    assertEquals(2, numbers.wrapperInt);
    assertEquals(300L, numbers.primitiveLong);
    assertEquals(4L, numbers.wrapperLong);
    assertEquals((byte) 5, numbers.wrapperByte);
    assertEquals((short) 6, numbers.wrapperShort);
    assertEquals(7L, numbers.longArray[0]);
  }

  @Test
  void keepsStandardHandlingOfIntegersStringsAndNulls() throws Exception {
    Numbers numbers =
        mapper.readValue(
            "{\"primitiveInt\": 5, \"wrapperInt\": \"6\", \"primitiveLong\": null,"
                + " \"wrapperLong\": null}",
            Numbers.class);
    assertEquals(5, numbers.primitiveInt);
    assertEquals(6, numbers.wrapperInt);
    assertEquals(0L, numbers.primitiveLong);
    assertNull(numbers.wrapperLong);
  }
}
