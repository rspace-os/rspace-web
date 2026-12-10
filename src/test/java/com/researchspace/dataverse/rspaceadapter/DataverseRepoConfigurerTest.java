package com.researchspace.dataverse.rspaceadapter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.repository.spi.RepositoryConfigurer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DataverseSpringTest
public class DataverseRepoConfigurerTest {

  @Autowired private RepositoryConfigurer configurer;

  @Test
  public void testGetSubjects() {
    assertEquals(14, configurer.getSubjects().size());
  }

  @Test
  public void testGetLicenses() {
    assertEquals(2, configurer.getLicenseConfigInfo().getLicenses().size());
  }
}
