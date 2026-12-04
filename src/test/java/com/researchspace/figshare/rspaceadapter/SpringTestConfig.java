package com.researchspace.figshare.rspaceadapter;

import com.researchspace.figshare.impl.FigshareTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * Test configuration. Requires a personal token in figshare.realConnectionTest.token in
 * deployment.properties
 */
@Configuration
@Profile("figshare-test")
public class SpringTestConfig {

  @Autowired Environment env;

  @Bean
  FigshareTemplate figshareTemplate() {
    return new FigshareTemplate(env.getProperty("figshare.realConnectionTest.token"));
  }

  @Bean
  FigshareRSpaceRepository figshareRSpaceRepository() {
    FigshareRSpaceRepository repo = new FigshareRSpaceRepository();
    repo.setFigshare(figshareTemplate());
    return repo;
  }
}
