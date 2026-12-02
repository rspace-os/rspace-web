package com.researchspace.service.dmp;

import java.net.URL;

/**
 * What a deposit supplies for write-back to a plan. Either link may be null; {@code accessUrl} is
 * set only when {@code identifier} is null.
 *
 * @param repositoryApp display name of the repository deposited to
 * @param identifier the link in the deposit's DOI slot
 * @param accessUrl the repository link, used when there is no link in the DOI slot
 * @param identifierIsDoi whether {@code identifier} is on a configured DOI host; a Handle link in
 *     the DOI slot is not
 */
public record DepositReport(
    String repositoryApp, URL identifier, URL accessUrl, boolean identifierIsDoi) {

  /**
   * The value sent to a plan: the DOI-slot link, else the repository link, or null when neither.
   */
  public String valueToSend() {
    URL link = identifier != null ? identifier : accessUrl;
    return link == null ? null : link.toString();
  }

  /** Whether {@link #valueToSend()} is a DOI link. Any other link is a plain link. */
  public boolean sendsDoiLink() {
    return identifier != null && identifierIsDoi;
  }
}
