package com.researchspace.service.impl;

import com.researchspace.model.User;
import org.springframework.transaction.annotation.Transactional;

/** Creates SampleTemplates if they don't already exist. */
public interface SampleTemplateInitializer {

  /**
   * Creates the shared sample templates, and with rs.dev.seedData=true the shared forms, before the
   * application accepts user requests. By default, creates the sample templates only when none
   * exist. With rs.dev.seedData=true, creates each missing shared form and sample template by name.
   */
  @Transactional
  default void initializeSharedBuiltIns(User user) {
    createSampleTemplates(user);
  }

  /**
   * Creates default SampleTemplates, if none already exist
   *
   * @param user
   * @return The number of templates created. Zero if none were created (because sample templates
   *     already exist)
   */
  int createSampleTemplates(User user);
}
