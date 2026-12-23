package com.researchspace.figshare.rspaceadapter;

import com.researchspace.figshare.impl.FigshareTemplate;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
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
  JsonMessageSource messageSource() {
    return new JsonMessageSource();
  }

  @Bean
  MessageSourceUtils messageSourceUtils() {
    return new MessageSourceUtils(messageSource());
  }

  @Bean
  FigshareRSpaceRepository figshareRSpaceRepository() {
    FigshareRSpaceRepository repo = new FigshareRSpaceRepository();
    repo.clientFactory = cfg -> figshareTemplate();
    return repo;
  }
}
