package com.researchspace.service;

/**
 * Decides whether a publication can still be read by visitors who are not signed in. It depends
 * only on the sharing DAO and system settings, so the permission checks can call it.
 */
public interface PublicationAccessManager {

  /**
   * Returns whether the record has a public link from a publisher who may still publish.
   *
   * @param recordId the published record, not its parent notebook
   */
  boolean isPublishedByAllowedPublisher(Long recordId);
}
