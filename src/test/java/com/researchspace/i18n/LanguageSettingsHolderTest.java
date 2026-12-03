package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.service.LanguageSettingsStore;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LanguageSettingsHolderTest {

  @Mock private LanguageSettingsStore manager;

  private final StoredLanguageSettings french =
      new StoredLanguageSettings(
          new LanguageSettings(List.of("en-US", "fr-FR"), "fr-FR", true, false), "etag");

  @Test
  void loadsOnceAndKeepsTheResult() {
    when(manager.load()).thenReturn(french);
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);

    assertSame(french.settings(), holder.settings());
    assertSame(french, holder.stored());

    verify(manager, times(1)).load();
  }

  @Test
  void aFailedLoadServesEnglishAndTheNextCallRetries() {
    when(manager.load())
        .thenThrow(new IllegalStateException("database down"))
        .thenThrow(new IllegalStateException("database down"))
        .thenReturn(french);
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);

    assertNull(holder.stored());
    assertEquals(LanguageSettings.SEED, holder.settings());
    assertSame(french, holder.stored());

    verify(manager, times(3)).load();
  }

  @Test
  void aSavePublishesTheSavedSettings() {
    when(manager.load()).thenReturn(french);
    StoredLanguageSettings saved = new StoredLanguageSettings(LanguageSettings.SEED, "saved-etag");
    LanguageSettingsPatch patch = new LanguageSettingsPatch(List.of("en-US"), "en-US", null, null);
    User sysadmin = TestFactory.createAnyUser("sysadmin");
    when(manager.saveIfUnchanged("etag", patch, sysadmin)).thenReturn(saved);
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);
    holder.stored();

    assertSame(saved, holder.save("etag", patch, sysadmin));
    assertSame(saved, holder.stored());
  }

  @Test
  void aFailedSaveKeepsThePublishedSettings() {
    when(manager.load()).thenReturn(french);
    LanguageSettingsPatch patch = new LanguageSettingsPatch(null, null, false, null);
    User sysadmin = TestFactory.createAnyUser("sysadmin");
    when(manager.saveIfUnchanged("stale", patch, sysadmin))
        .thenThrow(new LanguageSettingsException(LanguageSettingsException.Reason.STALE));
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);
    holder.stored();

    assertThrows(LanguageSettingsException.class, () -> holder.save("stale", patch, sysadmin));
    assertSame(french, holder.stored());
  }
}
