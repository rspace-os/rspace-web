package com.researchspace.service.archive;

import static com.researchspace.testutils.RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;

import com.researchspace.archive.ArchivalDocumentParserRef;
import com.researchspace.archive.ArchivalFieldForm;
import com.researchspace.archive.ArchivalForm;
import com.researchspace.archive.model.ArchiveModelFactory;
import com.researchspace.core.util.TransformerUtils;
import com.researchspace.core.util.XMLReadWriteUtils;
import com.researchspace.dao.FieldFormDao;
import com.researchspace.dao.IconImgDao;
import com.researchspace.model.User;
import com.researchspace.model.field.AttachmentFieldForm;
import com.researchspace.model.field.FieldForm;
import com.researchspace.model.field.FieldType;
import com.researchspace.model.field.NumberFieldForm;
import com.researchspace.model.field.ReferenceFieldForm;
import com.researchspace.model.field.StringFieldForm;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.field.URIFieldForm;
import com.researchspace.model.field.rule.ConditionOperator;
import com.researchspace.model.field.rule.FieldDisplayRule;
import com.researchspace.model.record.FormState;
import com.researchspace.model.record.FormType;
import com.researchspace.model.record.IconEntity;
import com.researchspace.model.record.RSForm;
import com.researchspace.service.FormManager;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class FormImporterTest {
  @TempDir public File tempFolder;
  @Mock IconImgDao imgDao;
  @Mock FormManager formMgr;
  @Mock FieldFormDao fieldFormDao;
  @InjectMocks FormImporterImpl importer;

  final long OLD_FORM_ID = 123L;
  static final String GMO_KEY = "6f1c2e0a-0000-4000-8000-000000000001";
  static final String PERMIT_KEY = "6f1c2e0a-0000-4000-8000-000000000002";

  @Test
  public void importKeepsFieldKeysAndDisplayRules() {
    String rule = showWhenGmo("Yes");
    RSForm form = importForm(radio(GMO_KEY), string(PERMIT_KEY, rule));

    assertThat(form.getFieldForms())
        .extracting(FieldForm::getFieldKey)
        .containsExactly(GMO_KEY, PERMIT_KEY);
    assertThat(form.getFieldForms())
        .extracting(FieldForm::getDisplayRule)
        .containsExactly(null, rule);
  }

  @Test
  public void numberSourceRuleSurvivesAnXmlArchiveRoundTrip() throws Exception {
    RSForm exported = TestFactory.createAnyForm();
    exported.setId(OLD_FORM_ID);
    NumberFieldForm weight = new NumberFieldForm("Weight");
    weight.setFieldKey(GMO_KEY);
    weight.setColumnIndex(1);
    StringFieldForm reason = new StringFieldForm("Reason");
    reason.setFieldKey(PERMIT_KEY);
    reason.setColumnIndex(2);
    String rule =
        new FieldDisplayRule(GMO_KEY, ConditionOperator.GREATER_THAN, List.of("2.5")).toJson();
    reason.setDisplayRule(rule);
    exported.addFieldForm(weight);
    exported.addFieldForm(reason);
    File xml = new File(tempFolder, "form.xml");
    XMLReadWriteUtils.toXML(
        xml, new ArchiveModelFactory().createArchivalForm(exported, "form"), ArchivalForm.class);

    RSForm imported = importArchive(XMLReadWriteUtils.fromXML(xml, ArchivalForm.class, null, null));

    List<FieldForm> fields = imported.getFieldForms();
    assertThat(fields).extracting(FieldForm::getDisplayRule).containsExactly(null, null, rule);
  }

  @Test
  public void importKeepsHasValueRulesOnStringSources() {
    String hasValue =
        new FieldDisplayRule(GMO_KEY, ConditionOperator.HAS_VALUE, List.of()).toJson();

    RSForm form = importForm(string(GMO_KEY, null), string(PERMIT_KEY, hasValue));

    assertThat(form.getFieldForms())
        .extracting(FieldForm::getDisplayRule)
        .containsExactly(null, hasValue);
  }

  @Test
  public void importDropsRulesThatFailValidationButKeepsKeys() {
    RSForm form = importForm(radio(GMO_KEY), string(PERMIT_KEY, showWhenGmo("Maybe")));

    assertThat(form.getFieldForms())
        .extracting(FieldForm::getFieldKey)
        .containsExactly(GMO_KEY, PERMIT_KEY);
    assertThat(form.getFieldForms()).extracting(FieldForm::getDisplayRule).containsOnlyNulls();
  }

  @Test
  public void importDropsUnreadableRules() {
    RSForm form = importForm(radio(GMO_KEY), string(PERMIT_KEY, "{not json"));

    assertThat(form.getFieldForms())
        .extracting(FieldForm::getFieldKey)
        .containsExactly(GMO_KEY, PERMIT_KEY);
    assertThat(form.getFieldForms()).extracting(FieldForm::getDisplayRule).containsOnlyNulls();
  }

  @Test
  public void importDropsDuplicatedOrMalformedKeysTogetherWithRules() {
    RSForm duplicated = importForm(radio(GMO_KEY), string(GMO_KEY, showWhenGmo("Yes")));
    assertThat(duplicated.getFieldForms()).extracting(FieldForm::getFieldKey).containsOnlyNulls();
    assertThat(duplicated.getFieldForms())
        .extracting(FieldForm::getDisplayRule)
        .containsOnlyNulls();

    RSForm malformed = importForm(radio("GMO"), string(PERMIT_KEY, null));
    assertThat(malformed.getFieldForms()).extracting(FieldForm::getFieldKey).containsOnlyNulls();
  }

  @Test
  public void olderArchivesImportWithoutKeysOrRules() {
    RSForm form = importForm(radio(null), string(null, null));
    assertThat(form.getFieldForms()).extracting(FieldForm::getFieldKey).containsOnlyNulls();
    assertThat(form.getFieldForms()).extracting(FieldForm::getDisplayRule).containsOnlyNulls();
  }

  private RSForm importForm(ArchivalFieldForm... fields) {
    ArchivalForm archived = new ArchivalForm();
    archived.setFormId(OLD_FORM_ID);
    archived.setType("NORMAL");
    archived.setName("archived");
    archived.setModificationDate(1L);
    archived.setPublishingState("PUBLISHED");
    archived.setFormVersion("1");
    archived.getFieldFormList().addAll(List.of(fields));
    return importArchive(archived);
  }

  private RSForm importArchive(ArchivalForm archived) {
    ArchivalDocumentParserRef ref = new ArchivalDocumentParserRef();
    ref.setArchivalForm(archived);
    RSForm created = new RSForm();
    created.setId(2L);
    Mockito.when(formMgr.create(null)).thenReturn(created);
    Mockito.when(fieldFormDao.save(Mockito.any(FieldForm.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    return importer.makeRSForm(ref, null);
  }

  private static String showWhenGmo(String value) {
    return "{\"sourceFieldKey\":\""
        + GMO_KEY
        + "\",\"operator\":\"IS_ANY_OF\",\"values\":[\""
        + value
        + "\"]}";
  }

  private static ArchivalFieldForm radio(String key) {
    ArchivalFieldForm radio = new ArchivalFieldForm();
    radio.setType("Radio");
    radio.setName("GMO?");
    radio.setOptions("fieldChoices=Yes&fieldChoices=No");
    radio.setSelection("");
    radio.setFieldKey(key);
    return radio;
  }

  private static ArchivalFieldForm string(String key, String rule) {
    ArchivalFieldForm string = new ArchivalFieldForm();
    string.setType("String");
    string.setName("Permit");
    string.setDefaultValue("");
    string.setFieldKey(key);
    string.setDisplayRule(rule);
    return string;
  }

  @Test
  public void testFindIconFile() throws IOException {
    File iconFile = setUpFolderWithValidIconFile();
    ArchivalDocumentParserRef ref = new ArchivalDocumentParserRef();
    ArchivalForm form = new ArchivalForm();
    ref.setArchivalForm(form);
    ref.setFileList(TransformerUtils.toList(iconFile));
    assertThat(importer.findIconFile(ref, 123L)).isPresent();
  }

  @Test
  public void testIconSaved() throws IOException {
    File iconFile = setUpFolderWithValidIconFile();
    ArchivalDocumentParserRef ref = new ArchivalDocumentParserRef();
    ArchivalForm form = new ArchivalForm();

    form.setFormId(OLD_FORM_ID);
    ref.setArchivalForm(form);
    ref.setFileList(TransformerUtils.toList(iconFile));
    Mockito.when(imgDao.saveIconEntity(Mockito.any(IconEntity.class), Mockito.eq(Boolean.TRUE)))
        .thenReturn(new IconEntity());
    assertThat(importer.createFormIcon(ref, 2L)).isPresent();
    Mockito.verify(imgDao).saveIconEntity(Mockito.any(IconEntity.class), Mockito.eq(Boolean.TRUE));
  }

  @Test
  public void testIconSaveFailsGracefullyIfImageFileCannotBeParsed() throws IOException {
    File iconFile = setUpFolderWithInValidIconFile();
    ArchivalDocumentParserRef ref = new ArchivalDocumentParserRef();
    ArchivalForm form = new ArchivalForm();

    form.setFormId(OLD_FORM_ID);
    ref.setArchivalForm(form);
    ref.setFileList(TransformerUtils.toList(iconFile));
    assertThat(importer.createFormIcon(ref, 2L)).isNotPresent();
    Mockito.verify(imgDao, never())
        .saveIconEntity(Mockito.any(IconEntity.class), Mockito.eq(Boolean.TRUE));
  }

  @Test
  public void recreatesUriReferenceAndAttachmentFieldFormsWithTheirTypes() {
    User user = TestFactory.createAnyUser("importer");
    Mockito.when(formMgr.create(user)).thenReturn(new RSForm("new", "", user));
    Mockito.when(fieldFormDao.save(Mockito.any(FieldForm.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    ArchivalForm archivalForm = new ArchivalForm();
    archivalForm.setFormId(OLD_FORM_ID);
    archivalForm.setName("exported form");
    archivalForm.setType(FormType.NORMAL.name());
    archivalForm.setPublishingState(FormState.PUBLISHED.name());
    archivalForm.setFormVersion("1");
    ArchivalFieldForm stringField = archivalFieldForm("string", FieldType.STRING, true, 4);
    stringField.setDefaultValue("archived default");
    archivalForm
        .getFieldFormList()
        .addAll(
            List.of(
                archivalFieldForm("uri", FieldType.URI, true, 0),
                archivalFieldForm("reference", FieldType.REFERENCE, false, 1),
                archivalFieldForm("attachment", FieldType.ATTACHMENT, true, 2),
                archivalFieldForm("text", FieldType.TEXT, false, 3),
                stringField));
    ArchivalDocumentParserRef ref = new ArchivalDocumentParserRef();
    ref.setArchivalForm(archivalForm);

    List<FieldForm> imported = importer.makeRSForm(ref, user).getFieldForms();

    assertThat(imported)
        .extracting(FieldForm::getClass)
        .containsExactly(
            URIFieldForm.class,
            ReferenceFieldForm.class,
            AttachmentFieldForm.class,
            TextFieldForm.class,
            StringFieldForm.class);
    assertThat(imported)
        .extracting(FieldForm::getName)
        .containsExactly("uri", "reference", "attachment", "text", "string");
    assertThat(imported)
        .extracting(FieldForm::isMandatory)
        .containsExactly(true, false, true, false, true);
    assertEquals("archived default", ((StringFieldForm) imported.get(4)).getDefaultStringValue());
    for (int i = 0; i < imported.size(); i++) {
      assertEquals(i, imported.get(i).getColumnIndex());
    }
  }

  private ArchivalFieldForm archivalFieldForm(
      String name, FieldType type, boolean mandatory, int columnIndex) {
    ArchivalFieldForm fieldForm = new ArchivalFieldForm();
    fieldForm.setName(name);
    fieldForm.setType(type.getType());
    fieldForm.setMandatory(mandatory);
    fieldForm.setColumnIndex(columnIndex);
    return fieldForm;
  }

  // creates an icon file in test folder.
  private File setUpFolderWithValidIconFile() throws IOException {
    File icon = makeIconFile();
    // use real image
    IOUtils.copy(
        getInputStreamOnFromTestResourcesFolder("biggerLogo.png"), new FileOutputStream(icon));
    return icon;
  }

  private File setUpFolderWithInValidIconFile() throws IOException {
    File icon = makeIconFile();
    // use real image
    FileUtils.writeByteArrayToFile(icon, new byte[] {1, 2, 3, 4, 5});
    return icon;
  }

  private File makeIconFile() {
    File f = tempFolder;
    File icon = new File(f, "formIcon_" + OLD_FORM_ID + ".png");
    return icon;
  }
}
