package com.researchspace.i18n;

import org.springframework.context.ApplicationContext;
import org.springframework.test.util.AopTestUtils;

/**
 * Changes the language settings a shared Spring context uses for one test, and puts them back
 * afterwards.
 */
public final class LanguageSettingsFixture {

  private final LanguageSettingsHolder holder;

  private LanguageSettingsFixture(ApplicationContext context) {
    this.holder =
        AopTestUtils.getUltimateTargetObject(context.getBean(LanguageSettingsHolder.class));
  }

  public static LanguageSettingsFixture in(ApplicationContext context) {
    return new LanguageSettingsFixture(context);
  }

  /**
   * Serves {@code settings} without storing them. Only en-US ships with the build, so this is how a
   * test enables another language.
   */
  public LanguageSettingsFixture serve(LanguageSettings settings) {
    holder.replaceLoaded(new StoredLanguageSettings(settings, "test"));
    return this;
  }

  /** Forgets what this fixture served, so the next request loads the stored settings again. */
  public void restore() {
    holder.replaceLoaded(null);
  }
}
