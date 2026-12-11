package com.researchspace.integrations.clustermarket;

import com.researchspace.integrations.clustermarket.service.ClustermarketServiceImpl;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@EnableRetry
@Configuration
/*
 * Do not place this under webapp package as component scan from dispatcher-servlet context causes issues:
 * (Transactional advice or @Transactional does not work -  might be double proxying).
 */
public class ClustermarketConfig {

  /**
   * Shared by all requests, so at most {@link ClustermarketServiceImpl#MAX_POOL_SIZE} Clustermarket
   * calls run at once on the server. When the queue is full a submission is rejected (no
   * caller-runs), and the request answers 503.
   *
   * <p>Workers are created on request threads and inherit that request's Shiro subject, then serve
   * other users: tasks must never read the Shiro subject. No task decorator, so the service can
   * remove its own cancelled tasks from the queue.
   */
  @Bean(name = "clustermarketHttpExecutor")
  public ThreadPoolTaskExecutor clustermarketHttpExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(ClustermarketServiceImpl.MAX_POOL_SIZE);
    executor.setMaxPoolSize(ClustermarketServiceImpl.MAX_POOL_SIZE);
    executor.setKeepAliveSeconds(60);
    executor.setAllowCoreThreadTimeOut(true);
    executor.setQueueCapacity(1000);
    executor.setThreadNamePrefix("clustermarket-http-");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
    return executor;
  }
}
