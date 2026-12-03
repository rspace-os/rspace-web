package com.researchspace.service.impl;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.i18n.StoredLanguageSettings;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.LanguageSettingsManager;
import com.researchspace.service.SystemPropertyName;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service("languageSettingsManager")
public class LanguageSettingsManagerImpl implements LanguageSettingsManager {

  private final SystemPropertyDao systemPropertyDao;
  private final ShippedLanguages shippedLanguages;
  private final TransactionTemplate newReadTransaction;

  @Autowired
  public LanguageSettingsManagerImpl(
      SystemPropertyDao systemPropertyDao,
      ShippedLanguages shippedLanguages,
      PlatformTransactionManager transactionManager) {
    this.systemPropertyDao = systemPropertyDao;
    this.shippedLanguages = shippedLanguages;
    // REQUIRES_NEW here rather than in the shared txAdvice, which applies to every *Manager
    this.newReadTransaction = new TransactionTemplate(transactionManager);
    newReadTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    newReadTransaction.setReadOnly(true);
  }

  @Override
  public StoredLanguageSettings load() {
    String stored = newReadTransaction.execute(status -> readStoredValue());
    return StoredLanguageSettings.from(stored, shippedLanguages);
  }

  private String readStoredValue() {
    SystemPropertyValue row =
        systemPropertyDao.findByPropertyNameAndCommunity(
            SystemPropertyName.UI_LANGUAGES.getPropertyName(), null);
    if (row == null) {
      log.warn("No ui.languages system property value; using the default language settings");
      return null;
    }
    return row.getValue();
  }
}
