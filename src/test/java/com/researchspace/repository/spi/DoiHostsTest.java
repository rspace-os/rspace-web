package com.researchspace.repository.spi;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DoiHostsTest {

  @Test
  void aListedHostMatchesWhateverItsCaseOrTheSpacingOfTheList() {
    assertTrue(DoiHosts.contains("doi.org, dx.doi.org", "DX.DOI.ORG"));
  }

  @Test
  void anUnlistedOrMissingHostDoesNotMatch() {
    assertFalse(DoiHosts.contains("doi.org,dx.doi.org", "zenodo.org"));
    assertFalse(DoiHosts.contains("doi.org,dx.doi.org", null));
  }
}
