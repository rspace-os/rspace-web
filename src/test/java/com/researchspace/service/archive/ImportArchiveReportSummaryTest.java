package com.researchspace.service.archive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.TestFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

public class ImportArchiveReportSummaryTest {

  private static final Logger log = LoggerFactory.getLogger(ImportArchiveReportSummaryTest.class);

  // the mapper MappingJackson2HttpMessageConverter builds for @ResponseBody
  private final ObjectMapper mvcMapper = Jackson2ObjectMapperBuilder.json().build();

  private ImportArchiveReport report;

  @BeforeEach
  void setUp() {
    report = new ImportArchiveReport();
    StructuredDocument doc1 = TestFactory.createAnySD();
    doc1.setId(1L);
    StructuredDocument doc2 = TestFactory.createAnySD();
    doc2.setId(2L);
    report.addImportedRecord(doc1);
    report.addImportedRecord(doc2);
    report.addImportedMedia(TestFactory.createEcatImage(3L));
    User owner = TestFactory.createAnyUser("importer");
    Notebook notebook = TestFactory.createANotebook("nb", owner);
    notebook.setId(4L);
    report.addImportedNotebook(notebook);
    report.setValidationResult(ImportValidationRule.MANIFEST_FILE_PRESENT, false);
    report.setValidationResult(ImportValidationRule.ZIP_FILE_CAN_UNZIP, true);
    report.setValidationComplete(true);
    report.getErrorList().addErrorMsg("an error");
    report.getErrorList().addErrorMsgCode("importExport.import.some.code", "arg");
    report.getInfoList().addErrorMsg("an info");
    report.setExpandedZipFolderPath("/tmp/expanded");
    report.setComplete(true);
  }

  @Test
  void summaryHoldsNoEntitiesAndSerializes() throws Exception {
    byte[] summaryBytes = serialize(report.toSummary());
    log.info("Serialized size: summary {} bytes, report {}", summaryBytes.length, reportSize());

    List<String> classNames = new ArrayList<>();
    try (ObjectInputStream in = new ClassRecordingInputStream(summaryBytes, classNames)) {
      ImportArchiveReportSummary copy = (ImportArchiveReportSummary) in.readObject();
      assertThat(copy.getRecordInfo()).hasSize(2);
    }
    for (String name : classNames) {
      Class<?> type = Class.forName(name);
      assertFalse(BaseRecord.class.isAssignableFrom(type), name);
      assertFalse(EcatMediaFile.class.isAssignableFrom(type), name);
      assertFalse(ImportArchiveReport.class.isAssignableFrom(type), name);
      assertFalse(ImportArchiveReport.ValidationResult.class.isAssignableFrom(type), name);
    }
  }

  @Test
  void summaryJsonEqualsReportJson() throws Exception {
    String reportJson = mvcMapper.writeValueAsString(report);
    String summaryJson = mvcMapper.writeValueAsString(report.toSummary());

    // arrays compare in order; object keys do not, because the report's getter-only properties
    // come out in Class.getDeclaredMethods order, which varies between JVM runs
    assertEquals(mvcMapper.readTree(reportJson), mvcMapper.readTree(summaryJson));
    assertThat(mvcMapper.readTree(summaryJson).at("/errorList/errorMessages"))
        .extracting(JsonNode::asText)
        .containsExactly("an error", "importExport.import.some.code");
  }

  @Test
  void summaryWithoutRecordsKeepsEverythingElse() throws Exception {
    ObjectNode full = (ObjectNode) mvcMapper.valueToTree(report.toSummary());
    ObjectNode withoutRecords =
        (ObjectNode) mvcMapper.valueToTree(report.toSummaryWithoutRecords());

    assertThat(withoutRecords.get("recordInfo")).isEmpty();
    full.remove("recordInfo");
    withoutRecords.remove("recordInfo");
    assertEquals(full, withoutRecords);
  }

  // informational only: the report's entity graph may not be serializable at all
  private String reportSize() {
    try {
      return serialize(report).length + " bytes";
    } catch (IOException e) {
      return "not serializable (" + e + ")";
    }
  }

  private static byte[] serialize(Object o) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      out.writeObject(o);
    }
    return bytes.toByteArray();
  }

  private static final class ClassRecordingInputStream extends ObjectInputStream {
    private final List<String> classNames;

    ClassRecordingInputStream(byte[] bytes, List<String> classNames) throws IOException {
      super((InputStream) new ByteArrayInputStream(bytes));
      this.classNames = classNames;
    }

    @Override
    protected Class<?> resolveClass(ObjectStreamClass desc)
        throws IOException, ClassNotFoundException {
      classNames.add(desc.getName());
      return super.resolveClass(desc);
    }
  }
}
