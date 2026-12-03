package com.researchspace.service.impl;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsException;
import com.researchspace.i18n.LanguageSettingsException.Reason;
import com.researchspace.i18n.LanguageSettingsPatch;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.i18n.StoredLanguageSettings;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.LanguageSettingsStore;
import com.researchspace.service.SystemPropertyName;
import lombok.extern.slf4j.Slf4j;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service("languageSettingsStore")
public class LanguageSettingsStoreImpl implements LanguageSettingsStore {

  private final SystemPropertyDao systemPropertyDao;
  private final ShippedLanguages shippedLanguages;
  private final TransactionTemplate newReadTransaction;
  private final TransactionTemplate newWriteTransaction;

  @Autowired
  public LanguageSettingsStoreImpl(
      SystemPropertyDao systemPropertyDao,
      ShippedLanguages shippedLanguages,
      PlatformTransactionManager transactionManager) {
    this.systemPropertyDao = systemPropertyDao;
    this.shippedLanguages = shippedLanguages;
    this.newReadTransaction = new TransactionTemplate(transactionManager);
    newReadTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    newReadTransaction.setReadOnly(true);
    this.newWriteTransaction = new TransactionTemplate(transactionManager);
    newWriteTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public StoredLanguageSettings load() {
    String stored = newReadTransaction.execute(status -> readStoredValue());
    return StoredLanguageSettings.from(stored, shippedLanguages);
  }

  @Override
  public StoredLanguageSettings saveIfUnchanged(
      String expectedEtag, LanguageSettingsPatch patch, User subject) {
    if (subject == null || !subject.hasRole(Role.SYSTEM_ROLE)) {
      throw new AuthorizationException("Only a sysadmin can change the UI language settings");
    }
    StoredLanguageSettings saved =
        newWriteTransaction.execute(status -> compareAndWrite(expectedEtag, patch));
    log.info("UI language settings changed by [{}]: {}", subject.getUsername(), saved.settings());
    return saved;
  }

  private StoredLanguageSettings compareAndWrite(String expectedEtag, LanguageSettingsPatch patch) {
    SystemPropertyValue row = globalRow();
    if (row == null) {
      throw new IllegalStateException("The ui.languages system property value is missing");
    }
    StoredLanguageSettings current = StoredLanguageSettings.from(row.getValue(), shippedLanguages);
    if (!current.etag().equals(expectedEtag)) {
      throw new LanguageSettingsException(Reason.STALE);
    }
    LanguageSettings next = patch.applyTo(current.settings(), shippedLanguages);
    String value = next.toJson();
    row.setValue(value);
    systemPropertyDao.save(row);
    return StoredLanguageSettings.from(value, shippedLanguages);
  }

  private SystemPropertyValue globalRow() {
    return systemPropertyDao.findByPropertyNameAndCommunity(
        SystemPropertyName.UI_LANGUAGES.getPropertyName(), null);
  }

  private String readStoredValue() {
    SystemPropertyValue row = globalRow();
    if (row == null) {
      log.warn("No ui.languages system property value; using the default language settings");
      return null;
    }
    return row.getValue();
  }
}
