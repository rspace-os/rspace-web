package com.researchspace.service.archive.export;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static com.researchspace.core.util.progress.ProgressMonitor.NULL_MONITOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.archive.ArchivalImportConfig;
import com.researchspace.archive.ArchiveManifest;
import com.researchspace.archive.ExportRecordList;
import com.researchspace.archive.ExportScope;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.core.util.ZipUtils;
import com.researchspace.model.User;
import com.researchspace.model.dtos.AttachmentFieldDTO;
import com.researchspace.model.dtos.ChoiceFieldDTO;
import com.researchspace.model.dtos.DateFieldDTO;
import com.researchspace.model.dtos.FieldDisplayRuleDTO;
import com.researchspace.model.dtos.FormFieldSaveItem;
import com.researchspace.model.dtos.FormFieldSource;
import com.researchspace.model.dtos.NumberFieldDTO;
import com.researchspace.model.dtos.RadioFieldDTO;
import com.researchspace.model.dtos.ReferenceFieldDTO;
import com.researchspace.model.dtos.StringFieldDTO;
import com.researchspace.model.dtos.TextFieldDTO;
import com.researchspace.model.dtos.TimeFieldDTO;
import com.researchspace.model.dtos.UriFieldDTO;
import com.researchspace.model.field.AttachmentFieldForm;
import com.researchspace.model.field.ChoiceFieldForm;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.FieldForm;
import com.researchspace.model.field.FieldType;
import com.researchspace.model.field.RadioFieldForm;
import com.researchspace.model.field.ReferenceFieldForm;
import com.researchspace.model.field.StringFieldForm;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.field.URIFieldForm;
import com.researchspace.model.field.rule.FieldDisplayRule;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.archive.ArchiveExportServiceManager;
import com.researchspace.service.archive.ArchiveImporterManager;
import com.researchspace.service.archive.ImportArchiveReport;
import com.researchspace.service.archive.ImportStrategy;
import com.researchspace.testutils.ArchiveTestUtils;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * RSDEV-1140 regression test: an XML archive of ordinary multi-field documents must re-import with
 * every field's content intact <em>and</em> in the same order.
 *
 * <p>This is the committable, synthetic equivalent of the reported failure. It exercises the
 * form-rebuild path on import, which used to drop a non-deterministic number of trailing fields
 * (and intermittently NPE or scramble field order) even when the archive's form and document agree
 * on the field set, because the rebuild left a transient field form on the form's {@code
 * cascade=ALL, orphanRemoval=true} collection that later merges re-cascaded.
 *
 * <p>The loss only surfaces with a warm Hibernate / 2nd-level cache and several distinct
 * multi-field forms rebuilt in one transaction, so the test builds several documents (each from its
 * own multi-field form) into one archive and re-imports it repeatedly within a single JVM. Each
 * form's fields are reversed after creation so columnIndex order differs from creation order,
 * making field order a meaningful assertion (and mirroring a form whose fields were reordered after
 * creation). On the pre-fix code this fails; with the field-form persistence fix it passes every
 * time.
 */
public class ArchiveImportPreservesAllFieldsIT extends RealTransactionSpringTestBase {

  private static final int NUM_FORMS = Integer.getInteger("rsdev1140.forms", 4);
  private static final int FIELDS_PER_FORM = Integer.getInteger("rsdev1140.fields", 8);
  private static final int IMPORT_ITERATIONS = Integer.getInteger("rsdev1140.iterations", 3);

  @Autowired private ArchiveImporterManager importer;

  @Autowired
  @Qualifier("importUsersAndRecords")
  private ImportStrategy importStrategy;

  @Autowired
  @Qualifier("archiverServiceManager")
  private ArchiveExportServiceManager archiveService;

  @Autowired private ArchiveExportPlanner archivePlanner;

  @TempDir public File tempExportFolder;
  @TempDir public File tempImportFolder;

  @Test
  public void mandatoryFieldRemainsRequiredThroughXmlExportAndImport() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("exporter"));
    initUser(user);
    logoutAndLoginAs(user);

    String run = getRandomName(6);
    List<FieldDefinition> fieldDefinitions = allFieldDefinitions(run);

    RSForm form = formMgr.create(user);
    for (FieldDefinition fieldDefinition : fieldDefinitions) {
      formMgr.createFieldForm(fieldDefinition.source(), form.getId(), user);
    }
    formMgr.publish(form.getId(), true, null, user);

    StructuredDocument doc =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), form.getId(), user);
    String docName = "Doc_with_required_field_" + run;
    doc.setName(docName);
    String stringFieldName = "Mandatory_String_" + run;
    Field stringField =
        doc.getFields().stream()
            .filter(f -> f.getName().equals(stringFieldName))
            .findFirst()
            .orElseThrow();
    stringField.setFieldData("edited string value");
    fieldMgr.save(stringField, user);
    recordMgr.save(doc, user);

    ArchiveManifest manifest = new ArchiveManifest();
    ExportRecordList exportList = new ExportRecordList();
    exportList.add(doc.getOid());
    ArchiveExportConfig expCfg = createDefaultArchiveConfig(user, tempExportFolder);
    archivePlanner.updateExportListWithLinkedRecords(exportList, expCfg);
    File zipFile = archiveService.exportArchive(manifest, exportList, expCfg).getExportFile();

    File expandedArchive = newFolder(tempImportFolder, "expanded-export");
    ZipUtils.extractZip(zipFile, expandedArchive);
    File formXml = findXmlContaining(expandedArchive, "<name>" + fieldDefinitions.get(0).name());

    for (FieldDefinition fieldDefinition : fieldDefinitions) {
      assertEquals(
          Boolean.toString(fieldDefinition.mandatory()),
          getRequiredAttribute(formXml, "fieldForm", "name", fieldDefinition.name()),
          fieldDefinition.type() + " form field required flag");
    }
    assertThat(Files.readString(formXml.toPath())).doesNotContain("<isPassword>");
    assertEquals(
        "yes",
        getChildElementText(
            formXml, "fieldForm", "name", multiSelectChoiceFieldName(run), "multipleChoice"),
        "multi-select choice field flag");
    assertEquals(
        "true",
        getChildElementText(
            formXml, "fieldForm", "name", pickListRadioFieldName(run), "displayAsPickList"),
        "radio pick-list field flag");
    assertEquals(
        "true",
        getChildElementText(
            formXml, "fieldForm", "name", pickListRadioFieldName(run), "sortAlphabetic"),
        "radio sort-alphabetic field flag");

    ArchivalImportConfig importConfig =
        createDefaultArchiveImportConfig(user, newFolder(tempImportFolder, "imported-archive"));
    ImportArchiveReport report =
        importer.importArchive(zipFile, importConfig, NULL_MONITOR, importStrategy::doImport);

    assertTrue(report.isSuccessful());
    StructuredDocument importedDoc = findImportedDoc(report, docName, user);
    RSForm importedForm = formMgr.getWithPopulatedFieldForms(importedDoc.getForm().getId(), user);
    Map<String, Boolean> importedFieldRequirements =
        importedForm.getFieldForms().stream()
            .collect(Collectors.toMap(FieldForm::getName, FieldForm::isMandatory));
    Map<String, FieldForm> importedFields =
        importedForm.getFieldForms().stream().collect(Collectors.toMap(FieldForm::getName, f -> f));

    for (FieldDefinition fieldDefinition : fieldDefinitions) {
      assertEquals(
          fieldDefinition.mandatory(),
          importedFieldRequirements.get(fieldDefinition.name()),
          fieldDefinition.type() + " imported form field required flag");
    }
    assertEquals(
        "string value",
        ((StringFieldForm) importedFields.get(stringFieldName)).getDefaultStringValue());
    assertThat(importedDoc.getFields())
        .filteredOn(field -> field.getName().equals(stringFieldName))
        .extracting(Field::getFieldData)
        .containsExactly("edited string value");
    assertTrue(
        ((ChoiceFieldForm) importedFields.get(multiSelectChoiceFieldName(run))).isMultipleChoice(),
        "imported choice field remains multi-select");
    RadioFieldForm importedRadio = (RadioFieldForm) importedFields.get(pickListRadioFieldName(run));
    assertTrue(importedRadio.isShowAsPickList(), "imported radio field remains a pick-list");
    assertTrue(
        importedRadio.isSortAlphabetic(), "imported radio field remains sorted alphabetically");
  }

  @Test
  public void uriReferenceAndAttachmentFieldsKeepTypeAndContentThroughXmlExportAndImport()
      throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("exporter"));
    initUser(user);
    logoutAndLoginAs(user);

    String run = getRandomName(6);
    List<FieldDefinition> fieldDefinitions =
        List.of(
            new FieldDefinition(
                "Uri_" + run, true, FieldType.URI, new UriFieldDTO("Uri_" + run, true)),
            new FieldDefinition(
                "Reference_" + run,
                false,
                FieldType.REFERENCE,
                new ReferenceFieldDTO("Reference_" + run, false)),
            new FieldDefinition(
                "Attachment_" + run,
                true,
                FieldType.ATTACHMENT,
                new AttachmentFieldDTO("Attachment_" + run, true)),
            new FieldDefinition(
                "Text_" + run,
                false,
                FieldType.TEXT,
                new TextFieldDTO<TextFieldForm>("Text_" + run, false, "")));
    Map<String, String> contentByField =
        Map.of(
            "Uri_" + run, "https://example.org/" + run,
            "Reference_" + run, "SD123",
            "Attachment_" + run, "attachment_" + run + ".txt",
            "Text_" + run, "<p>text " + run + "</p>");

    RSForm form = formMgr.create(user);
    for (FieldDefinition fieldDefinition : fieldDefinitions) {
      formMgr.createFieldForm(fieldDefinition.source(), form.getId(), user);
    }
    formMgr.publish(form.getId(), true, null, user);

    StructuredDocument doc =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), form.getId(), user);
    String docName = "Doc_with_uri_reference_attachment_" + run;
    doc.setName(docName);
    for (Field field : doc.getFields()) {
      field.setFieldData(contentByField.get(field.getName()));
      fieldMgr.save(field, user);
    }
    recordMgr.save(doc, user);

    ExportRecordList exportList = new ExportRecordList();
    exportList.add(doc.getOid());
    ArchiveExportConfig expCfg = createDefaultArchiveConfig(user, tempExportFolder);
    archivePlanner.updateExportListWithLinkedRecords(exportList, expCfg);
    File zipFile =
        archiveService.exportArchive(new ArchiveManifest(), exportList, expCfg).getExportFile();

    ArchivalImportConfig importConfig =
        createDefaultArchiveImportConfig(user, newFolder(tempImportFolder, "imported-archive"));
    ImportArchiveReport report =
        importer.importArchive(zipFile, importConfig, NULL_MONITOR, importStrategy::doImport);

    assertTrue(
        report.isSuccessful(), report.getErrorList().getAllErrorMessagesAsStringsSeparatedBy("; "));
    StructuredDocument importedDoc = findImportedDoc(report, docName, user);
    RSForm importedForm = formMgr.getWithPopulatedFieldForms(importedDoc.getForm().getId(), user);
    List<FieldForm> importedFieldForms =
        importedForm.getFieldForms().stream()
            .sorted(Comparator.comparingInt(FieldForm::getColumnIndex))
            .collect(Collectors.toList());

    assertThat(importedFieldForms)
        .extracting(FieldForm::getName)
        .containsExactlyElementsOf(
            fieldDefinitions.stream().map(FieldDefinition::name).collect(Collectors.toList()));
    assertThat(importedFieldForms)
        .extracting(FieldForm::getType)
        .containsExactlyElementsOf(
            fieldDefinitions.stream().map(FieldDefinition::type).collect(Collectors.toList()));
    assertThat(importedFieldForms)
        .extracting(FieldForm::isMandatory)
        .containsExactlyElementsOf(
            fieldDefinitions.stream().map(FieldDefinition::mandatory).collect(Collectors.toList()));
    assertThat(importedFieldForms)
        .extracting(FieldForm::getClass)
        .containsExactly(
            URIFieldForm.class,
            ReferenceFieldForm.class,
            AttachmentFieldForm.class,
            TextFieldForm.class);

    List<Field> importedFields =
        importedDoc.getFields().stream()
            .sorted(Comparator.comparingInt(Field::getColumnIndex))
            .collect(Collectors.toList());
    assertThat(importedFields)
        .extracting(Field::getType)
        .containsExactlyElementsOf(
            fieldDefinitions.stream().map(FieldDefinition::type).collect(Collectors.toList()));
    for (Field field : importedFields) {
      assertEquals(
          contentByField.get(field.getName()),
          field.getFieldData(),
          field.getType() + " field content");
    }
  }

  @Test
  public void importedDocumentIsSignableOnlyIfItsArchivedValuesAllowIt() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("exporter"));
    initUser(user);
    logoutAndLoginAs(user);

    // Reason is mandatory, and shown only while Weight is above 2
    String run = getRandomName(6);
    String shownOnlyInArchive = "Doc_default_weight_1_archived_4_" + run;
    String hiddenOnlyInArchive = "Doc_default_weight_4_archived_1_" + run;
    ExportRecordList exportList = new ExportRecordList();
    exportList.add(createRuleDocument(user, shownOnlyInArchive, "1", "4").getOid());
    exportList.add(createRuleDocument(user, hiddenOnlyInArchive, "4", "1").getOid());

    ArchiveExportConfig expCfg = createDefaultArchiveConfig(user, tempExportFolder);
    expCfg.setExportScope(ExportScope.SELECTION);
    archivePlanner.updateExportListWithLinkedRecords(exportList, expCfg);
    File zipFile =
        archiveService.exportArchive(new ArchiveManifest(), exportList, expCfg).getExportFile();
    ImportArchiveReport report =
        importer.importArchive(
            zipFile,
            createDefaultArchiveImportConfig(user, tempImportFolder),
            NULL_MONITOR,
            importStrategy::doImport);

    assertTrue(report.isSuccessful());
    StructuredDocument reasonShown = findImportedDoc(report, shownOnlyInArchive, user);
    assertEquals("4", reasonShown.getFields().get(0).getFieldData());
    assertImportedReasonKeepsItsRule(reasonShown, user);
    assertFalse(reasonShown.isAllFieldsValid(), "the empty mandatory Reason is shown");

    StructuredDocument reasonHidden = findImportedDoc(report, hiddenOnlyInArchive, user);
    assertEquals("1", reasonHidden.getFields().get(0).getFieldData());
    assertImportedReasonKeepsItsRule(reasonHidden, user);
    assertTrue(reasonHidden.isAllFieldsValid(), "the empty mandatory Reason is hidden");
  }

  private StructuredDocument createRuleDocument(
      User user, String docName, String defaultWeight, String archivedWeight) throws Exception {
    String weightKey = UUID.randomUUID().toString();
    RSForm form = formMgr.create(user);
    formMgr.saveFields(
        form.getId(),
        List.of(
            new FormFieldSaveItem(
                null,
                FieldType.NUMBER.getType(),
                weightKey,
                null,
                new NumberFieldDTO<>("", "", "", defaultWeight, FieldType.NUMBER, "Weight")),
            new FormFieldSaveItem(
                null,
                FieldType.STRING.getType(),
                null,
                new FieldDisplayRuleDTO(weightKey, "GREATER_THAN", List.of("2")),
                new StringFieldDTO<>("Reason", true, ""))),
        user);
    formMgr.publish(form.getId(), true, null, user);

    StructuredDocument doc =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), form.getId(), user);
    doc.setName(docName);
    Field weight = doc.getFields().get(0);
    weight.setFieldData(archivedWeight);
    fieldMgr.save(weight, user);
    recordMgr.save(doc, user);
    return doc;
  }

  private void assertImportedReasonKeepsItsRule(StructuredDocument imported, User user) {
    RSForm form = formMgr.getWithPopulatedFieldForms(imported.getForm().getId(), user);
    String weightKey = form.getFieldForms().get(0).getFieldKey();
    String rule = form.getFieldForms().get(1).getDisplayRule();
    assertNotNull(rule, "imported Reason keeps its display rule");
    assertEquals(weightKey, FieldDisplayRule.fromJson(rule).sourceFieldKey());
  }

  @Test
  public void everyFieldOfEveryDocumentSurvivesRepeatedImportInOrder() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("exporter"));
    initUser(user);
    logoutAndLoginAs(user);

    String run = getRandomName(6);
    // docName -> field names in display (columnIndex) order, the order we assert round-trips.
    Map<String, List<String>> expectedOrder = new LinkedHashMap<>();
    // docName -> (field name -> unique content marker).
    Map<String, Map<String, String>> markers = new LinkedHashMap<>();
    ExportRecordList exportList = new ExportRecordList();

    for (int f = 0; f < NUM_FORMS; f++) {
      RSForm form = formMgr.create(user);
      for (int i = 0; i < FIELDS_PER_FORM; i++) {
        formMgr.createFieldForm(
            new TextFieldDTO<TextFieldForm>("Field_" + f + "_" + i, ""), form.getId(), user);
      }
      // Reverse the field order so columnIndex order differs from creation order, then publish.
      List<Long> reversedIds =
          formMgr.getWithPopulatedFieldForms(form.getId(), user).getFieldForms().stream()
              .sorted(Comparator.comparingInt(FieldForm::getColumnIndex))
              .map(FieldForm::getId)
              .collect(Collectors.toList());
      Collections.reverse(reversedIds);
      formMgr.reorderFields(form.getId(), reversedIds, user);
      formMgr.publish(form.getId(), true, null, user);

      StructuredDocument doc =
          recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), form.getId(), user);
      String docName = "Doc_" + f + "_" + run;
      doc.setName(docName);

      List<Field> orderedFields =
          doc.getFields().stream()
              .sorted(Comparator.comparingInt(Field::getColumnIndex))
              .collect(Collectors.toList());
      List<String> order = new ArrayList<>();
      Map<String, String> docMarkers = new LinkedHashMap<>();
      for (int i = 0; i < orderedFields.size(); i++) {
        Field field = orderedFields.get(i);
        String marker = "MARK_" + run + "_" + f + "_" + i;
        order.add(field.getName());
        docMarkers.put(field.getName(), marker);
        field.setFieldData(field.getName() + " content " + marker);
        fieldMgr.save(field, user);
      }
      recordMgr.save(doc, user);
      expectedOrder.put(docName, order);
      markers.put(docName, docMarkers);
      exportList.add(doc.getOid());
    }

    // Export all documents into one archive.
    ArchiveManifest manifest = new ArchiveManifest();
    ArchiveExportConfig expCfg = createDefaultArchiveConfig(user, tempExportFolder);
    expCfg.setExportScope(ExportScope.SELECTION);
    archivePlanner.updateExportListWithLinkedRecords(exportList, expCfg);
    String zipName =
        archiveService.exportArchive(manifest, exportList, expCfg).getExportFile().getName();
    File zipFile = new File(tempExportFolder, zipName);

    // Re-import repeatedly in this JVM; assert every field of every document survives, in order.
    List<String> failures = new ArrayList<>();
    for (int iteration = 1; iteration <= IMPORT_ITERATIONS; iteration++) {
      try {
        ArchivalImportConfig iconfig =
            createDefaultArchiveImportConfig(
                user, newFolder(tempImportFolder, "import-" + iteration));
        ImportArchiveReport report =
            importer.importArchive(zipFile, iconfig, NULL_MONITOR, importStrategy::doImport);
        if (!report.isSuccessful()) {
          failures.add(
              String.format(
                  "iteration %d: import reported failure: %s",
                  iteration, report.getErrorList().getAllErrorMessagesAsStringsSeparatedBy("; ")));
          continue;
        }
        for (Map.Entry<String, List<String>> docEntry : expectedOrder.entrySet()) {
          String docName = docEntry.getKey();
          StructuredDocument imported = findImportedDoc(report, docName, user);
          List<Field> orderedFields =
              imported.getFields().stream()
                  .sorted(Comparator.comparingInt(Field::getColumnIndex))
                  .collect(Collectors.toList());
          List<String> importedOrder =
              orderedFields.stream().map(Field::getName).collect(Collectors.toList());
          String allData =
              orderedFields.stream().map(Field::getFieldData).reduce("", (a, b) -> a + "\n" + b);

          for (Map.Entry<String, String> m : markers.get(docName).entrySet()) {
            if (!allData.contains(m.getValue())) {
              failures.add(
                  String.format(
                      "iteration %d, %s: lost content of field '%s' (importedFields=%s)",
                      iteration, docName, m.getKey(), importedOrder));
            }
          }
          if (!importedOrder.equals(docEntry.getValue())) {
            failures.add(
                String.format(
                    "iteration %d, %s: field order changed: expected %s but got %s",
                    iteration, docName, docEntry.getValue(), importedOrder));
          }
        }
      } catch (Exception e) {
        failures.add(String.format("iteration %d: threw %s", iteration, e));
      }
    }

    assertThat(failures)
        .as(
            String.format(
                "RSDEV-1140: archive import dropped or reordered field content on %d check(s)"
                    + " across %d imports of %d documents (%d fields each). Failures:%n%s",
                failures.size(),
                IMPORT_ITERATIONS,
                NUM_FORMS,
                FIELDS_PER_FORM,
                String.join("\n", failures)))
        .isEmpty();
  }

  @Test
  public void signStateReflectsImportedFieldValues() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("exporter"));
    initUser(user);
    logoutAndLoginAs(user);
    String run = getRandomName(6);

    // a document created from each form starts with the opposite sign state to its saved content
    StructuredDocument filledDoc =
        createSingleMandatoryTextFieldDoc(user, "Filled_" + run, "", "imported value");
    StructuredDocument clearedDoc =
        createSingleMandatoryTextFieldDoc(user, "Cleared_" + run, "default value", "");

    ExportRecordList exportList = new ExportRecordList();
    exportList.add(filledDoc.getOid());
    exportList.add(clearedDoc.getOid());
    ArchiveExportConfig expCfg = createDefaultArchiveConfig(user, tempExportFolder);
    expCfg.setExportScope(ExportScope.SELECTION);
    archivePlanner.updateExportListWithLinkedRecords(exportList, expCfg);
    File zipFile =
        archiveService.exportArchive(new ArchiveManifest(), exportList, expCfg).getExportFile();

    ImportArchiveReport report =
        importer.importArchive(
            zipFile,
            createDefaultArchiveImportConfig(user, newFolder(tempImportFolder, "sign-state")),
            NULL_MONITOR,
            importStrategy::doImport);

    assertTrue(report.isSuccessful());
    assertTrue(
        findImportedDoc(report, filledDoc.getName(), user).isAllFieldsValid(),
        "imported document with its mandatory field filled is signable");
    assertFalse(
        findImportedDoc(report, clearedDoc.getName(), user).isAllFieldsValid(),
        "imported document with its mandatory field empty is not signable");
  }

  private StructuredDocument createSingleMandatoryTextFieldDoc(
      User user, String docName, String defaultValue, String content) {
    RSForm form = formMgr.create(user);
    formMgr.createFieldForm(
        new TextFieldDTO<TextFieldForm>("Mandatory_" + docName, true, defaultValue),
        form.getId(),
        user);
    formMgr.publish(form.getId(), true, null, user);
    StructuredDocument doc =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), form.getId(), user);
    assertEquals(defaultValue.isEmpty(), !doc.isAllFieldsValid(), "sign state on creation");
    doc.setName(docName);
    Field field = doc.getFields().get(0);
    field.setFieldData(content);
    fieldMgr.save(field, user);
    doc.setAllFieldsValid(!content.isEmpty());
    recordMgr.save(doc, user);
    return doc;
  }

  private StructuredDocument findImportedDoc(ImportArchiveReport report, String name, User user) {
    for (BaseRecord rec : report.getImportedRecords()) {
      if (rec.isStructuredDocument() && name.equals(rec.getName())) {
        // getRecordWithFields eagerly initialises the fields collection so it can be read outside
        // the import transaction (plain get() leaves it as a lazy proxy).
        return (StructuredDocument) recordMgr.getRecordWithFields(rec.getId(), user);
      }
    }
    throw new IllegalStateException("imported document '" + name + "' not found in report");
  }

  private static List<FieldDefinition> allFieldDefinitions(String run) {
    return List.of(
        new FieldDefinition(
            "Mandatory_Number_" + run,
            true,
            FieldType.NUMBER,
            new NumberFieldDTO<>(
                "1", "10", "2", "5", FieldType.NUMBER, "Mandatory_Number_" + run, true)),
        new FieldDefinition(
            "Optional_Number_" + run,
            false,
            FieldType.NUMBER,
            new NumberFieldDTO<>(
                "1", "10", "2", "5", FieldType.NUMBER, "Optional_Number_" + run, false)),
        new FieldDefinition(
            "Mandatory_String_" + run,
            true,
            FieldType.STRING,
            new StringFieldDTO<>("Mandatory_String_" + run, true, "string value")),
        new FieldDefinition(
            "Optional_String_" + run,
            false,
            FieldType.STRING,
            new StringFieldDTO<>("Optional_String_" + run, false, "string value")),
        new FieldDefinition(
            "Mandatory_Text_" + run,
            true,
            FieldType.TEXT,
            new TextFieldDTO<TextFieldForm>("Mandatory_Text_" + run, true, "text value")),
        new FieldDefinition(
            "Optional_Text_" + run,
            false,
            FieldType.TEXT,
            new TextFieldDTO<TextFieldForm>("Optional_Text_" + run, false, "text value")),
        new FieldDefinition(
            "Mandatory_Radio_" + run,
            true,
            FieldType.RADIO,
            new RadioFieldDTO<>(
                "0=alpha&1=beta", "alpha", "Mandatory_Radio_" + run, false, false, true)),
        new FieldDefinition(
            "Optional_Radio_" + run,
            false,
            FieldType.RADIO,
            new RadioFieldDTO<>(
                "0=alpha&1=beta", "alpha", "Optional_Radio_" + run, false, false, false)),
        new FieldDefinition(
            pickListRadioFieldName(run),
            true,
            FieldType.RADIO,
            new RadioFieldDTO<>(
                "0=gamma&1=alpha&2=beta", "alpha", pickListRadioFieldName(run), true, true, true)),
        new FieldDefinition(
            multiSelectChoiceFieldName(run),
            true,
            FieldType.CHOICE,
            new ChoiceFieldDTO<>(
                "0=alpha&1=beta", "yes", "0=alpha", multiSelectChoiceFieldName(run), true)),
        new FieldDefinition(
            "Optional_Choice_" + run,
            false,
            FieldType.CHOICE,
            new ChoiceFieldDTO<>(
                "0=alpha&1=beta", "yes", "0=alpha", "Optional_Choice_" + run, false)),
        new FieldDefinition(
            "Mandatory_Date_" + run,
            true,
            FieldType.DATE,
            new DateFieldDTO<>(
                "2026-09-22",
                "2026-09-01",
                "2026-09-30",
                "yyyy-MM-dd",
                "Mandatory_Date_" + run,
                true)),
        new FieldDefinition(
            "Optional_Date_" + run,
            false,
            FieldType.DATE,
            new DateFieldDTO<>(
                "2026-09-22",
                "2026-09-01",
                "2026-09-30",
                "yyyy-MM-dd",
                "Optional_Date_" + run,
                false)),
        new FieldDefinition(
            "Mandatory_Time_" + run,
            true,
            FieldType.TIME,
            new TimeFieldDTO<>("10:30", "09:00", "17:00", "HH:mm", "Mandatory_Time_" + run, true)),
        new FieldDefinition(
            "Optional_Time_" + run,
            false,
            FieldType.TIME,
            new TimeFieldDTO<>("10:30", "09:00", "17:00", "HH:mm", "Optional_Time_" + run, false)));
  }

  private record FieldDefinition(
      String name,
      boolean mandatory,
      FieldType type,
      FormFieldSource<? extends FieldForm> source) {}

  private static String multiSelectChoiceFieldName(String run) {
    return "MultiSelect_Choice_" + run;
  }

  private static String pickListRadioFieldName(String run) {
    return "PickList_Radio_" + run;
  }

  private static File newFolder(File root, String... subDirs) throws IOException {
    String subFolder = String.join("/", subDirs);
    File result = new File(root, subFolder);
    if (!result.mkdirs()) {
      throw new IOException("Couldn't create folders " + root);
    }
    return result;
  }

  private File findXmlContaining(File expandedArchive, String expectedText) throws Exception {
    for (File xmlFile : ArchiveTestUtils.getAllXMLFilesInArchive(expandedArchive)) {
      if (Files.readString(xmlFile.toPath()).contains(expectedText)) {
        return xmlFile;
      }
    }
    throw new IllegalStateException("No exported XML file contained '" + expectedText + "'");
  }

  private String getRequiredAttribute(
      File xmlFile, String elementName, String childElementName, String childValue)
      throws Exception {
    Element element = findElementByChildText(xmlFile, elementName, childElementName, childValue);
    return element.getAttribute("required");
  }

  private String getChildElementText(
      File xmlFile,
      String elementName,
      String childElementName,
      String childValue,
      String targetChildElementName)
      throws Exception {
    Element element = findElementByChildText(xmlFile, elementName, childElementName, childValue);
    NodeList children = element.getElementsByTagName(targetChildElementName);
    if (children.getLength() == 0) {
      throw new IllegalStateException(
          "No <" + targetChildElementName + "> in " + elementName + " named " + childValue);
    }
    return children.item(0).getTextContent();
  }

  private Element findElementByChildText(
      File xmlFile, String elementName, String childElementName, String childValue)
      throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    Document document = factory.newDocumentBuilder().parse(xmlFile);
    NodeList elements = document.getElementsByTagName(elementName);
    for (int i = 0; i < elements.getLength(); i++) {
      Element element = (Element) elements.item(i);
      NodeList childElements = element.getElementsByTagName(childElementName);
      if (childElements.getLength() > 0
          && childValue.equals(childElements.item(0).getTextContent())) {
        return element;
      }
    }
    throw new IllegalStateException(
        "No <" + elementName + "> in " + xmlFile + " has <" + childElementName + ">" + childValue);
  }
}
