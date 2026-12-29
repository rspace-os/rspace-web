package com.researchspace.i18n;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.SystemPropertyName;
import java.util.List;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changes the language settings a shared Spring context uses for one test, and puts them back
 * afterwards: either served directly, or through the shipped catalogs and the stored {@code
 * ui.languages} row.
 *
 * <p>Only en-US ships with the build, and no second catalog may ship before the language settings
 * page does, so tests that store settings with several languages replace the shipped-languages
 * bean's catalog list in place. Every change to the catalogs or the row empties {@link
 * LanguageSettingsHolder}, so the next request loads the settings again, as after a restart.
 */
public final class LanguageSettingsFixture {

  private static final String BY_TAG = "byTag";

  private final ShippedLanguages shipped;
  private final LanguageSettingsHolder holder;
  private final SystemPropertyDao systemPropertyDao;
  private final PlatformTransactionManager transactionManager;
  private final Object originalCatalogs;
  private final String originalRow;

  private LanguageSettingsFixture(ApplicationContext context) {
    this.shipped = AopTestUtils.getUltimateTargetObject(context.getBean(ShippedLanguages.class));
    this.holder =
        AopTestUtils.getUltimateTargetObject(context.getBean(LanguageSettingsHolder.class));
    this.systemPropertyDao = context.getBean(SystemPropertyDao.class);
    this.transactionManager = context.getBean(PlatformTransactionManager.class);
    this.originalCatalogs = ReflectionTestUtils.getField(shipped, BY_TAG);
    this.originalRow = storedRow();
  }

  public static LanguageSettingsFixture in(ApplicationContext context) {
    return new LanguageSettingsFixture(context);
  }

  /**
   * Serves {@code settings} without storing them. Only en-US ships with the build, so this is how a
   * test enables another language without changing the catalogs.
   */
  public LanguageSettingsFixture serve(LanguageSettings settings) {
    holder.replaceLoaded(new StoredLanguageSettings(settings, "test"));
    return this;
  }

  /** Makes exactly these catalogs ship. */
  public LanguageSettingsFixture ship(String... tags) {
    ReflectionTestUtils.setField(
        shipped, BY_TAG, ReflectionTestUtils.getField(new ShippedLanguages(List.of(tags)), BY_TAG));
    holder.replaceLoaded(null);
    return this;
  }

  /** Writes and commits the global {@code ui.languages} row. */
  public LanguageSettingsFixture store(String json) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              SystemPropertyValue row = globalRow();
              row.setValue(json);
              systemPropertyDao.save(row);
            });
    holder.replaceLoaded(null);
    return this;
  }

  /** The committed value of the global {@code ui.languages} row. */
  public String storedRow() {
    return new TransactionTemplate(transactionManager).execute(status -> globalRow().getValue());
  }

  /** Puts back the catalogs and the stored row this fixture found, and forgets served settings. */
  public void restore() {
    ReflectionTestUtils.setField(shipped, BY_TAG, originalCatalogs);
    store(originalRow);
  }

  private SystemPropertyValue globalRow() {
    return systemPropertyDao.findByPropertyNameAndCommunity(
        SystemPropertyName.UI_LANGUAGES.getPropertyName(), null);
  }
}
