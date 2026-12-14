package com.researchspace.repository.spi;

import java.util.Arrays;
import java.util.Locale;

/** The one rule for whether a link's host is a DOI host, as set by {@code deposit.doi.hosts}. */
public final class DoiHosts {

  private DoiHosts() {}

  /**
   * @param configuredHosts comma-separated DOI hosts, such as {@code doi.org,dx.doi.org}
   * @param host a link's host, or null when the link has none
   * @return whether the host is one of the configured hosts, ignoring case and spacing
   */
  public static boolean contains(String configuredHosts, String host) {
    return host != null
        && Arrays.stream(configuredHosts.split(","))
            .map(configured -> configured.trim().toLowerCase(Locale.ROOT))
            .anyMatch(host.toLowerCase(Locale.ROOT)::equals);
  }
}
