package com.researchspace.model.units;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import javax.measure.Quantity;
import javax.measure.quantity.Area;
import javax.measure.quantity.CatalyticActivity;
import org.junit.jupiter.api.Test;
import tech.units.indriya.quantity.Quantities;
import tech.units.indriya.unit.Units;

public class KelvinToCelsiusTest {

  @Test
  public void addEnzymeActivities() {
    // 1 EU  = 16.67 nanokatal
    Quantity<CatalyticActivity> nanos = Quantities.getQuantity(16.67, RSUnits.NANOKATAL);
    Quantity<CatalyticActivity> enzymeUnits = Quantities.getQuantity(1, RSUnits.ENZYME_UNIT);
    assertThat(enzymeUnits.add(nanos).getValue().doubleValue()).isCloseTo(2.0, within(0.01));
  }

  @Test
  public void areas() {
    // 1 EU  = 16.67 nanokatal
    Quantity<Area> km_sq = Quantities.getQuantity(10, RSUnits.KM_SQUARED);
    Quantity<Area> m_sq = Quantities.getQuantity(10, Units.SQUARE_METRE);
    System.err.println(m_sq.add(km_sq));
  }
}
