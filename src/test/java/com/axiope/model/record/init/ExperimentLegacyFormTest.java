package com.axiope.model.record.init;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
 * field. Booting prod over them must not break new-account content setup.
 */
@ExtendWith(MockitoExtension.class)
class ExperimentLegacyFormTest {

  private static final String IMAGE_LINK = "<img class=\"startup-image\"/>";

  @Mock IBuiltInPersistor persistor;

  private final User user = TestFactory.createAnyUser("anyuser");
  private ResourceBundle bundle;
  private Experiment experiment;

  @BeforeEach
  void setUp() {
    bundle = BuiltinContentMessages.forLocale(Locale.forLanguageTag("en-US"));
    String formName = bundle.getString("form.experiment.name");
    RSForm legacyForm = new RecordFactory().createExperimentForm(formName, "legacy", user);
    when(persistor.findFormByName(formName)).thenReturn(legacyForm);
    experiment = new Experiment();
    experiment.setResourceBundle(bundle);
    experiment.setM_initializer(persistor);
    assertTrue(experiment.isForm(formName));
  }

  @Test
  void createExamplesSkipsMissingDateField() {
    when(persistor.loadImageReturnTextFieldLink(
            any(), anyString(), anyString(), any(), any(), anyInt(), anyInt()))
        .thenReturn(IMAGE_LINK);

    List<StructuredDocument> examples =
        assertDoesNotThrow(() -> experiment.createExamples(user, new UserFolderSetupImpl()));

    assertEquals(1, examples.size());
    StructuredDocument example = examples.get(0);
    verify(persistor, times(2)).saveRecord(example);
    assertEquals(
        bundle.getString("form.experimentE2.objectiveFieldValue"),
        fieldData(example, "form.experiment.objectiveFieldName"));
    assertThat(fieldData(example, "form.experiment.methodFieldName"))
        .contains(IMAGE_LINK)
        .doesNotContain("null");
    assertThat(fieldData(example, "form.experiment.resultsFieldName"))
        .contains(IMAGE_LINK)
        .doesNotContain("null");
  }

  @Test
  void createTemplatesSkipsMissingDateField() {
    List<StructuredDocument> templates = assertDoesNotThrow(() -> experiment.createTemplates(user));

    assertEquals(1, templates.size());
    StructuredDocument template = templates.get(0);
    verify(persistor).saveRecord(template);
    assertEquals(
        bundle.getString("form.experimentT1.objectiveFieldValue"),
        fieldData(template, "form.experiment.objectiveFieldName"));
  }

  private String fieldData(StructuredDocument doc, String fieldNameKey) {
    return doc.getField(bundle.getString(fieldNameKey)).getFieldData();
  }
}
