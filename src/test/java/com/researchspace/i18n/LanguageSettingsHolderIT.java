package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.LanguageSettingsManager;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class LanguageSettingsHolderIT extends RealTransactionSpringTestBase {

  @Autowired private SystemPropertyDao systemPropertyDao;
  @Autowired private LanguageSettingsManager languageSettingsManager;
  @Autowired private ShippedLanguages shippedLanguages;

  @Test
  void coldLoadOnAThreadWithoutATransactionReadsALongCommittedValue() throws Exception {
    // well over the old varchar(255) limit, and normalised to the seed
    String longValue =
        "{\"enabled\":[\"en-US\""
            + ",\"en-US\"".repeat(60)
            + "],\"default\":\"en-US\","
            + "\"userChoice\":true,\"browserDetection\":false}";
    assertTrue(longValue.length() > 255);
    String original = writeStoredValue(longValue);
    ExecutorService filterThread = Executors.newSingleThreadExecutor();
    try {
      LanguageSettingsHolder coldHolder = new LanguageSettingsHolder(languageSettingsManager);

      StoredLanguageSettings loaded =
          filterThread
              .submit(
                  () -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    return coldHolder.stored();
                  })
              .get(30, TimeUnit.SECONDS);

      assertEquals(StoredLanguageSettings.from(longValue, shippedLanguages), loaded);
      assertEquals(LanguageSettings.SEED, loaded.settings());
    } finally {
      filterThread.shutdownNow();
      writeStoredValue(original);
    }
  }

  /** Writes and commits the global row, returning its previous value. */
  private String writeStoredValue(String value) {
    return new TransactionTemplate(getTxMger())
        .execute(
            status -> {
              SystemPropertyValue row =
                  systemPropertyDao.findByPropertyNameAndCommunity(
                      SystemPropertyName.UI_LANGUAGES.getPropertyName(), null);
              String previous = row.getValue();
              row.setValue(value);
              systemPropertyDao.save(row);
              return previous;
            });
  }
}
