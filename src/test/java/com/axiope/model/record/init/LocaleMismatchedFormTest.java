package com.axiope.model.record.init;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * rtPCR and ELISA share a form name across en-US and fr-FR. After a database seeded in English
 * restarts in French, first-login setup finds the English form and must not fail on its English
 * field names.
 */
@ExtendWith(MockitoExtension.class)
class LocaleMismatchedFormTest {

  private static final ResourceBundle EN_US =
      BuiltinContentMessages.forLocale(Locale.forLanguageTag("en-US"));
  private static final ResourceBundle FR_FR =
      BuiltinContentMessages.forLocale(Locale.forLanguageTag("fr-FR"));

  @Mock IBuiltInPersistor persistor;

  private final User user = TestFactory.createAnyUser("anyuser");

  static Stream<Arguments> builtinsSharingFormName() {
    return Stream.of(
        Arguments.of((Supplier<BuiltinContent>) RtPCR::new, "form.rtpcr.name", "form.rtpcr.date"),
        Arguments.of(
            (Supplier<BuiltinContent>) Elisa::new, "form.elisa.name", "form.elisa.protocol"));
  }

  @ParameterizedTest
  @MethodSource("builtinsSharingFormName")
  void createExamplesSkipsFormSeededInAnotherLocale(
      Supplier<BuiltinContent> builtin, String formNameKey, String fieldNameKey) {
    String formName = EN_US.getString(formNameKey);
    assertEquals(formName, FR_FR.getString(formNameKey));
    assertNotEquals(EN_US.getString(fieldNameKey), FR_FR.getString(fieldNameKey));

    BuiltinContent english = builtin.get();
    english.setResourceBundle(EN_US);
    english.setM_initializer(persistor);
    RSForm englishForm = english.createForm(user);
    when(persistor.findFormByName(formName)).thenReturn(englishForm);

    BuiltinContent french = builtin.get();
    french.setResourceBundle(FR_FR);
    french.setM_initializer(persistor);
    assertTrue(french.isForm(formName));

    List<StructuredDocument> examples = french.createExamples(user, new UserFolderSetupImpl());

    assertTrue(examples.isEmpty());
    verify(persistor, never()).saveRecord(any());
  }
}
