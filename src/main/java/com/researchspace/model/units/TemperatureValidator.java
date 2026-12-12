package com.researchspace.model.units;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Utility class for validating temperature measurements are sane:
 *
 * <ul>
 *   <li>Units are a recognised temperature unit
 *   <li>Value is &gt= absolute zero
 * </ul>
 *
 * If <code>value</code> is null then the validator returns <code>true</code>
 */
public class TemperatureValidator {

  // Exact, so a value at absolute zero in any unit is not rejected by a floating-point conversion.
  private static final Map<RSUnitDef, BigDecimal> ABSOLUTE_ZERO =
      Map.of(
          RSUnitDef.CELSIUS, new BigDecimal("-273.15"),
          RSUnitDef.KELVIN, BigDecimal.ZERO,
          RSUnitDef.FAHRENHEIT, new BigDecimal("-459.67"));

  public static boolean validate(Quantifiable value) {
    if (value == null) {
      return true;
    }
    if (!RSUnitDef.exists(value.getUnitId())) {
      return false;
    }
    RSUnitDef def = RSUnitDef.getUnitById(value.getUnitId());
    if (!RSUnits.TEMPERATURE_CATEGORY.equalsIgnoreCase(def.getCategory())) {
      return false;
    }
    // A present temperature must carry a number, or a malformed request's Bean Validation pass
    // would throw and become a 500.
    if (value.getNumericValue() == null) {
      return false;
    }

    BigDecimal absoluteZero = ABSOLUTE_ZERO.get(def);
    return absoluteZero != null && value.getNumericValue().compareTo(absoluteZero) >= 0;
  }
}
