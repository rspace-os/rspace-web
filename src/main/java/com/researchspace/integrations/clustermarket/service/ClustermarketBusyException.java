package com.researchspace.integrations.clustermarket.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The shared Clustermarket HTTP executor refused more work because too many requests are waiting.
 * The rows fetched before the refusal are already cached; the user can try again.
 */
@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public class ClustermarketBusyException extends RuntimeException {
  public ClustermarketBusyException(Throwable cause) {
    super("Clustermarket HTTP executor is saturated", cause);
  }
}
