package com.axiope.model.record.init;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.model.User;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.RecordFactory;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Databases first initialised under the legacy run profile hold an Experiment form with no Date
 * field. Booting prod over them must not break first-login content creation.
 */
@ExtendWith(MockitoExtension.class)
class ExperimentLegacyFormTest {

  @Mock IBuiltInPersistor persistor;

  private final User user = TestFactory.createAnyUser("anyuser");
  private ResourceBundle bundle;
  private Experiment experiment;

  @BeforeEach
  void setUp() {
    bundle = BuiltinContentMessages.forLocale(Locale.forLanguageTag("en-US"));
    RSForm legacyForm =
        new RecordFactory()
            .createExperimentForm(bundle.getString("form.experiment.name"), "legacy", user);
    experiment = new Experiment();
    experiment.setResourceBundle(bundle);
    experiment.setM_initializer(persistor);
    experiment.m_form = legacyForm;
  }

  @Test
  void createExamplesSkipsMissingDateField() {
    String dateField = bundle.getString("form.experiment.dateFieldName");

    List<StructuredDocument> examples =
        assertDoesNotThrow(() -> experiment.createExamples(user, new UserFolderSetupImpl()));

    assertEquals(1, examples.size());
    assertNull(examples.get(0).getField(dateField));
    assertFalse(
        examples
            .get(0)
            .getField(bundle.getString("form.experiment.objectiveFieldName"))
            .getFieldData()
            .isEmpty());
  }

  @Test
  void createTemplatesSkipsMissingDateField() {
    List<StructuredDocument> templates = assertDoesNotThrow(() -> experiment.createTemplates(user));

    assertEquals(1, templates.size());
  }
}
