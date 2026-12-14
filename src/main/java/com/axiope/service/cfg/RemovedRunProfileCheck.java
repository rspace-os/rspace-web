package com.axiope.service.cfg;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Stops startup under the removed {@code run} profile with a message that says to use {@code prod}.
 * Without it, startup fails later on the missing {@code loggingInitializer} bean.
 */
@Component
@Profile("run")
public class RemovedRunProfileCheck implements BeanFactoryPostProcessor {

  @Override
  public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
    throw new IllegalStateException(
        "The 'run' Spring profile was removed (RSDEV-1867). Start RSpace with"
            + " -Dspring.profiles.active=prod, or without -Dspring.profiles.active.");
  }
}
