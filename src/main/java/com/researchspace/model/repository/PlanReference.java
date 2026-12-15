package com.researchspace.model.repository;

import com.researchspace.model.dmps.DMPSource;

/**
 * A plan ticked in the export dialog, as written into an export and handed to a repository.
 *
 * @param title the plan's title
 * @param source the platform the plan came from
 * @param platformName the platform's display name, empty when the platform is unknown
 * @param identifier the plan's link, or null when the plan has none
 */
public record PlanReference(
    String title, DMPSource source, String platformName, String identifier) {

  /**
   * @return true when the plan has a link
   */
  public boolean hasIdentifier() {
    return identifier != null;
  }
}
