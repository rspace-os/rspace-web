package com.researchspace.i18n.api.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.i18n.api.v2.LanguagePreferenceController.Document;
import com.researchspace.i18n.api.v2.LanguagePreferenceController.Language;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.UserManager;
import java.util.List;
import java.util.Locale.LanguageRange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LanguagePreferenceControllerTest {

  private static final LanguageSettings WITH_GERMAN =
      new LanguageSettings(List.of("en-US", "de-DE"), "en-US", true, true);

  @Mock private LanguageSettingsHolder languageSettings;
  @Mock private UserManager userManager;

  @Test
  void theDocumentComesFromOneSettingsReadWhenAnAdminSavesMeanwhile() {
    when(languageSettings.settings()).thenReturn(WITH_GERMAN, LanguageSettings.SEED);
    when(userManager.getPreferenceForUsername("alice", Preference.UI_LANGUAGE))
        .thenReturn(new UserPreference(Preference.UI_LANGUAGE, null, "de-DE"));
    LanguagePreferenceController controller =
        new LanguagePreferenceController(
            languageSettings, new ShippedLanguages(List.of("en-US", "de-DE")), userManager);

    Document document =
        controller.get(ApiV2Caller.direct(new User("alice")), LanguageRange.parse("de-DE"));

    assertEquals("de-DE", document.language());
    assertEquals("de-DE", document.effectiveLanguage());
    assertEquals("de-DE", document.automaticLanguage());
    assertEquals(
        List.of("en-US", "de-DE"), document.available().stream().map(Language::tag).toList());
    assertEquals(List.of("de-DE", "en-US"), document.suggested());
  }
}
