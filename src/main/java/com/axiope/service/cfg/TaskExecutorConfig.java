package com.axiope.service.cfg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TaskExecutorConfig {

  @Value("${default.taskExecutor.core}")
  Integer defaultTaskExecutorCore;

  @Value("${default.taskExecutor.max}")
  Integer defaultTaskExecutorMax;

  @Value("${default.taskExecutor.queue}")
  Integer defaultTaskExecutorQueue;

  @Value("${index.taskExecutor.queue}")
  Integer indexTaskExecutorQueue;

  @Value("${docConverter.taskExecutor.core}")
  Integer docConverterTaskExecutorCore;

  @Value("${docConverter.taskExecutor.max}")
  Integer docConverterTaskExecutorMax;

  @Value("${docConverter.taskExecutor.queue}")
  Integer docConverterTaskExecutorQueue;
}
