package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.service.LanguageSettingsManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LanguageSettingsHolderTest {

  @Mock private LanguageSettingsManager manager;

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
    when(manager.load()).thenThrow(new IllegalStateException("database down")).thenReturn(french);
    LanguageSettingsHolder holder = new LanguageSettingsHolder(manager);

    assertEquals(LanguageSettings.SEED, holder.settings());
    assertSame(french, holder.stored());

    verify(manager, times(2)).load();
  }

  @Test
  void storedIsNullWhileLoadingFails() {
    when(manager.load()).thenThrow(new IllegalStateException("database down"));

    assertNull(new LanguageSettingsHolder(manager).stored());
  }
}
