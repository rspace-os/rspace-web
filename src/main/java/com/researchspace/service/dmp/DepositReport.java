package com.researchspace.service.dmp;

import java.net.URL;
import java.util.Locale;
import java.util.Set;

/**
 * What a deposit supplies for write-back to a plan. Either value may be null; {@code accessUrl} is
 * set only when {@code identifier} is null.
 *
 * @param repositoryApp display name of the repository deposited to
 * @param identifier the DOI link
 * @param accessUrl the repository link, used when there is no DOI link
 */
public record DepositReport(String repositoryApp, URL identifier, URL accessUrl) {

  private static final Set<String> DOI_HOSTS = Set.of("doi.org", "dx.doi.org");

  /** The value sent to a plan: the DOI link, else the repository link, or null when neither. */
  public String valueToSend() {
    URL link = identifier != null ? identifier : accessUrl;
    return link == null ? null : link.toString();
  }

  /**
   * Whether {@link #valueToSend()} is a DOI link: the link in the DOI slot, with host {@code
   * doi.org} or {@code dx.doi.org}. Any other link, such as a Handle link, is a plain link.
   */
  public boolean sendsDoiLink() {
    return identifier != null
        && identifier.getHost() != null
        && DOI_HOSTS.contains(identifier.getHost().toLowerCase(Locale.ROOT));
  }
}
