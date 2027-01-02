package com.researchspace.dataverse.rspaceadapter;

import com.researchspace.repository.spi.RepositoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;

/** Wires up classes and produces Beans for this component. */
@Configuration
@Profile("dataverse-test")
public class DataverseSpringConfig {

  @Bean(name = "configurerDataverse")
  public RepositoryConfigurer configurer() {
    DataverseRepoConfigurer rc = new DataverseRepoConfigurer();
    ClassPathResource subjects = new ClassPathResource("subjects.txt");
    rc.setResource(subjects);
    return rc;
  }
}
