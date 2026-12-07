package com.researchspace.service;

import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Picks the reason shown to users when a repository deposit fails. */
public final class DepositFailureReason {

  private DepositFailureReason() {}

  /**
   * @return the reason to show: a {@link DepositValidationException}'s message, or the repository's
   *     own error reply when there is one: an HTTP error response, or a {@link RestClientException}
   *     with no cause, which repository clients such as Dataverse's throw with the reply text.
   *     Other errors, such as a failed connection or a failure to read the export, can name server
   *     file paths, so they get a generic reason and stay in the log.
   */
  public static String of(MessageSourceUtils messages, Exception e) {
    if (e instanceof DepositValidationException
        || e instanceof RestClientResponseException
        || (e instanceof RestClientException && e.getCause() == null)) {
      return e.getMessage();
    }
    return messages.getMessage("repository.deposit.unexplainedError");
  }
}
