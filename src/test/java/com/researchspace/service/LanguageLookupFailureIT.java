package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.dao.UserDao;
import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsFixture;
import com.researchspace.model.User;
import com.researchspace.model.preference.Preference;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.bean.override.BeanOverrideTestExecutionListener;
import org.springframework.test.context.bean.override.mockito.MockitoResetTestExecutionListener;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/** A language lookup that fails inside a transaction falls back without rolling that work back. */
@TestExecutionListeners(
    value = {BeanOverrideTestExecutionListener.class, MockitoResetTestExecutionListener.class},
    mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
class LanguageLookupFailureIT extends RealTransactionSpringTestBase {

  @MockitoSpyBean private UserDao spiedUserDao;
  @MockitoSpyBean private SystemPropertyDao spiedSystemPropertyDao;
  @Autowired private UserLocaleService userLocaleService;

  private LanguageSettingsFixture languages;

  @AfterEach
  void restoreLanguages() {
    // the fixture writes the stored row back through the spied DAO
    reset(spiedSystemPropertyDao);
    if (languages != null) {
      languages.restore();
    }
  }

  @Test
  void aFailedPreferenceReadLetsTheCallersTransactionCommit() {
    languages =
        LanguageSettingsFixture.in(applicationContext)
            .serve(new LanguageSettings(List.of("en-US", "fr-FR"), "en-US", true, false));
    User user = createAndSaveUser(getRandomAlphabeticString("langfail"));
    doThrow(new DataAccessResourceFailureException("simulated"))
        .when(spiedUserDao)
        .getPreferenceForUsername(user.getUsername(), Preference.UI_LANGUAGE);

    new TransactionTemplate(getTxMger())
        .executeWithoutResult(
            status -> {
              userMgr.setPreference(Preference.DROPBOX, "true", user.getUsername());
              assertEquals(Locale.forLanguageTag("en-US"), userLocaleService.getLocaleFor(user));
            });

    verify(spiedUserDao).getPreferenceForUsername(user.getUsername(), Preference.UI_LANGUAGE);

    assertTrue(userMgr.getPreferenceForUser(user, Preference.DROPBOX).getValueAsBoolean());
  }

  @Test
  void aFailedSettingsLoadLetsTheCallersTransactionCommit() {
    User user = createAndSaveUser(getRandomAlphabeticString("settingsfail"));
    languages = LanguageSettingsFixture.in(applicationContext);
    clearInvocations(spiedSystemPropertyDao);
    String property = SystemPropertyName.UI_LANGUAGES.getPropertyName();
    doThrow(new DataAccessResourceFailureException("simulated"))
        .when(spiedSystemPropertyDao)
        .findByPropertyNameAndCommunity(property, null);
    // empties the holder, so the next lookup loads the settings
    languages.ship("en-US");

    new TransactionTemplate(getTxMger())
        .executeWithoutResult(
            status -> {
              userMgr.setPreference(Preference.DROPBOX, "true", user.getUsername());
              assertEquals(Locale.forLanguageTag("en-US"), userLocaleService.getDefaultLocale());
            });

    verify(spiedSystemPropertyDao).findByPropertyNameAndCommunity(property, null);

    assertTrue(userMgr.getPreferenceForUser(user, Preference.DROPBOX).getValueAsBoolean());
  }
}
