package com.researchspace.service.inventory.impl;

import com.researchspace.core.testutilJU5.JakartaValidatorTestJU5;
import org.junit.jupiter.api.Test;

/** RSDEV-1921: the API caps subsample creation and splitting at 100, as the web interface does. */
class SubSampleCountLimitsTest extends JakartaValidatorTestJU5 {

  @Test
  void newSubSamplesAcceptOneToOneHundred() {
    assertValid(new SubSampleApiPostConfig(1L, 1, null));
    assertValid(new SubSampleApiPostConfig(1L, 100, null));
    assertNErrors(new SubSampleApiPostConfig(1L, 0, null), 1);
    assertNErrors(new SubSampleApiPostConfig(1L, 101, null), 1);
  }

  @Test
  void splitAcceptsTwoToOneHundred() {
    assertValid(SubSampleDuplicateConfig.split(1L, 2));
    assertValid(SubSampleDuplicateConfig.split(1L, 100));
    assertNErrors(SubSampleDuplicateConfig.split(1L, 1), 1);
    assertNErrors(SubSampleDuplicateConfig.split(1L, 101), 1);
  }
}
