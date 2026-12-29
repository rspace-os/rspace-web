package com.researchspace.export.pdf;

import static com.researchspace.testutils.NetFilesTestFactory.createAnyNfsFileStore;
import static com.researchspace.testutils.TestFactory.createAnySD;
import static com.researchspace.testutils.TestFactory.createAnySDWithText;
import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.export.externalworkflows.ExternalWorkflowHtmlGenerator;
import com.researchspace.integrations.galaxy.service.ExternalWorkFlowTestMother;
import com.researchspace.linkedelements.FieldContents;
import com.researchspace.linkedelements.FieldParser;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.elninventory.ListOfMaterials;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData.ExternalService;
import com.researchspace.model.field.ChoiceFieldForm;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.inventory.DigitalObjectIdentifier;
import com.researchspace.model.inventory.DigitalObjectIdentifier.IdentifierOtherProperty;
import com.researchspace.model.inventory.DigitalObjectIdentifier.IdentifierType;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.repository.spi.ExternalId;
import com.researchspace.repository.spi.IdentifierScheme;
import com.researchspace.service.AuditManager;
import com.researchspace.service.EcatCommentManager;
import com.researchspace.service.ExternalWorkFlowDataManager;
import com.researchspace.service.NfsManager;
import com.researchspace.service.UserExternalIdResolver;
import com.researchspace.testutils.TestFactory;
import com.researchspace.testutils.VelocityTestUtils;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.velocity.app.VelocityEngine;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class HTMLStringGeneratorTest {

  private static final String OrcidId = "1234-5678";
  private @Mock EcatCommentManager commentMgr;
  private @Mock AuditManager auditManager;
  private @Mock NfsManager netFileManager;
  private @Mock FieldParser fieldParser;
  private @Mock UserExternalIdResolver resolver;
  private @Mock ExternalWorkFlowDataManager externalWorkFlowDataManagerMock;
  private @Mock ExternalWorkflowHtmlGenerator externalWorkflowHtmlGeneratorMock;

  @InjectMocks HTMLStringGeneratorForExport htmlGenerator;
  ExportToFileConfig cfg;
  RichTextUpdater rtu;
  private final int EXPECTED_FIXED_META_COUNT = 6;

  static final String HTML_WITH_EMPTY_COLSPAN =
      "<table><tbody> <tr> <td colspan=\"\" rowspan=\"\" style=\"display:"
          + " table-cell;\">P.1</td></tr><tr> <td colspan=\"2\" rowspan=\"3\" style=\"display:"
          + " table-cell;\">P.2</td></tr><tr> <td colspan=\"\" rowspan=\"\" style=\"display:"
          + " table-cell;\">P.2</td></tr></tbody></table>";

  @BeforeEach
  public void setUp() throws Exception {
    ExportFormat.valueOf("WORD");

    htmlGenerator.setUrlPrefix("http://test.com");
    rtu = new RichTextUpdater();
    cfg = new ExportToFileConfig();

    VelocityEngine vel =
        VelocityTestUtils.setupVelocity("src/main/resources/velocityTemplates/textFieldElements");
    rtu.setVelocity(vel);
  }

  private void stubEmptyNfsElements() {
    when(fieldParser.findFieldElementsInContentForCssClass(
            Mockito.any(FieldContents.class), Mockito.anyString(), Mockito.anyString()))
        .thenReturn(new FieldContents());
  }

  private void stubNoExternalId() {
    when(resolver.getExternalIdForUser(
            Mockito.any(User.class), Mockito.any(IdentifierScheme.class)))
        .thenReturn(Optional.empty());
  }

  private void stubDefaults() {
    stubEmptyNfsElements();
    stubNoExternalId();
  }

  @Test
  public void testGetNfsElements() {
    stubNoExternalId();
    // given a document with an NfsLink
    final long fileStoreId = 21L;
    final String relativeFilePath = "/file.txt";
    final String relativeFolderPath = "/files";
    String nfsStr =
        rtu.generateURLStringForNfs(fileStoreId, relativeFilePath, false)
            + rtu.generateURLStringForNfs(fileStoreId, relativeFolderPath, true);

    StructuredDocument anyDoc = createAnySDWithText(nfsStr);
    anyDoc.setId(1L);
    // and some parsed content
    FieldContents fieldWithNfsLink = new FieldContents();
    NfsElement nfsFile = new NfsElement(fileStoreId, relativeFilePath);
    fieldWithNfsLink.addElement(nfsFile, "/anylink", NfsElement.class);
    NfsElement nfsFolder = new NfsElement(fileStoreId, relativeFilePath);
    fieldWithNfsLink.addElement(nfsFolder, "/anylink", NfsElement.class);

    Mockito.when(
            fieldParser.findFieldElementsInContentForCssClass(
                Mockito.any(FieldContents.class), Mockito.anyString(), Mockito.anyString()))
        .thenReturn(fieldWithNfsLink);
    NfsFileStore afs = createAnyNfsFileStore(createAnyUser("any"));
    afs.setId(fileStoreId);
    Mockito.when(netFileManager.getNfsFileStore(fileStoreId)).thenReturn(afs);
    // when HTML is generated for PDF
    ExportProcessorInput documentData = htmlGenerator.extractHtmlStr(anyDoc, cfg);
    // then NFS links are set into document Data
    assertTrue(documentData.hasNfsLinks());
    assertEquals(documentData.getNfsLinks().size(), 2);
    assertEquals(
        afs.getFileSystem().getUrl(), documentData.getNfsLinks().get(0).getFileSystemUrl());
    assertEquals(
        afs.getFileSystem().getUrl(), documentData.getNfsLinks().get(1).getFileSystemUrl());
  }

  @Test
  public void testGetComments() {
    stubDefaults();
    String commentStr = rtu.generateURLStringForCommentLink("1");
    StructuredDocument anyDoc = createAnySDWithText(commentStr);
    anyDoc.setId(1L);

    ExportToFileConfig cfg = makeConfig();
    // now set config to not include comments
    cfg.setComments(false);
    ExportProcessorInput documentData = htmlGenerator.extractHtmlStr(anyDoc, cfg);
    verify(commentMgr, never()).getCommentItems(1L);
    assertThat(documentData.getComments()).isEmpty();
    // now set config to  include comments
    cfg.setComments(true);
    documentData = htmlGenerator.extractHtmlStr(anyDoc, cfg);
    verify(commentMgr, times(1)).getCommentItems(1L);
    assertThat(documentData.getComments()).hasSize(1);
    assertTrue(documentData.hasComments());
    assertNull(documentData.getRevisionInfo());
  }

  // this is so that links in PDFs will work.
  private ExportToFileConfig makeConfig() {
    ExportToFileConfig cfg = new ExportToFileConfig();
    cfg.setComments(true);
    cfg.setProvenance(false);
    return cfg;
  }

  @Test
  public void testMakeLinksAbsolute() {
    stubDefaults();
    EcatDocumentFile doc = TestFactory.createEcatDocument(2L, createAnyUser("any"));
    String attachmentHTML = rtu.generateURLString(doc);
    StructuredDocument anydoc = TestFactory.createAnySDWithText(attachmentHTML);
    anydoc.setId(1L);
    htmlGenerator.setUrlPrefix("http://demo.researchspace.com");
    ExportToFileConfig cfg = makeConfig();
    ExportProcessorInput documentData = htmlGenerator.extractHtmlStr(anydoc, cfg);
    assertThat(documentData.getDocumentAsHtml())
        .contains("http://demo.researchspace.com/Streamfile/2");

    BaseRecord any = createAnySD();
    any.setId(3L);
    String linkedRecordhtml = rtu.generateURLStringForInternalLink(any);
    anydoc = TestFactory.createAnySDWithText(linkedRecordhtml);
    anydoc.setId(1L);
    documentData = htmlGenerator.extractHtmlStr(anydoc, cfg);
    assertThat(documentData.getDocumentAsHtml())
        .as(documentData.getDocumentAsHtml())
        .contains("http://demo.researchspace.com/globalId/SD3");

    String externalLink = rtu.generateAnyURLStringForExternalDocLink();
    anydoc = TestFactory.createAnySDWithText(externalLink);
    anydoc.setId(1L);
    documentData = htmlGenerator.extractHtmlStr(anydoc, cfg);
    String documentAsHtml = documentData.getDocumentAsHtml();
    assertThat(documentAsHtml).contains("http://demo.researchspace.com");
    // check metadata elements are added
    Document htmlDoc = Jsoup.parse(documentAsHtml);
    assertThat(htmlDoc.getElementsByTag("meta")).hasSize(EXPECTED_FIXED_META_COUNT);

    assertEquals(
        2,
        StringUtils.countMatches(documentAsHtml, "http://externanalLink.com/someId"),
        documentAsHtml);
  }

  @Test
  public void testIncludeMetaInformation() {
    stubEmptyNfsElements();
    when(resolver.getExternalIdForUser(
            Mockito.any(User.class), Mockito.any(IdentifierScheme.class)))
        .thenReturn(Optional.of(new ExternalId(IdentifierScheme.ORCID, OrcidId)));
    StructuredDocument anyDoc = createAnySDWithText("any");
    anyDoc.setId(1L);
    ExportProcessorInput input = htmlGenerator.extractHtmlStr(anyDoc, cfg);
    String documentAsHtml = input.getDocumentAsHtml();
    // check metadata elements are added
    Document htmlDoc = Jsoup.parse(documentAsHtml);
    assertThat(htmlDoc.getElementsByTag("meta")).hasSize(EXPECTED_FIXED_META_COUNT + 1);
    assertThat(htmlDoc.getElementsByTag("meta"))
        .anyMatch(el -> el.attr("content").contains(OrcidId));
    // assert we can put utf chars into MSWord export
    assertThat(htmlDoc.getElementsByTag("meta"))
        .anyMatch(el -> el.attr("charset").contains("UTF-8"));
  }

  @Test
  public void testIncludeListOfMaterials() {
    stubDefaults();
    User anyUser = createAnyUser("any");

    // create a doc with list of materials
    StructuredDocument anyDoc = createAnySDWithText("any");
    anyDoc.setId(1L);
    ListOfMaterials lom = new ListOfMaterials();
    lom.setName("test lom");
    Sample testSample = TestFactory.createBasicSampleOutsideContainer(anyUser);
    SubSample testSubSample = testSample.getSubSamples().get(0);
    lom.addMaterial(testSample, null);
    lom.addMaterial(testSubSample, testSubSample.getQuantity());
    anyDoc.getFields().get(0).addListOfMaterials(lom);

    ExportProcessorInput input = htmlGenerator.extractHtmlStr(anyDoc, cfg);
    String documentAsHtml = input.getDocumentAsHtml();
    assertThat(documentAsHtml).as(documentAsHtml).contains("test lom");
    assertThat(documentAsHtml).as(documentAsHtml).contains("SAMPLE");
    assertThat(documentAsHtml).as(documentAsHtml).contains("SUBSAMPLE");
    assertThat(documentAsHtml).as(documentAsHtml).doesNotContain("CONTAINER");
  }

  @Test
  public void testIncludeInstrumentInListOfMaterials() {
    stubDefaults();
    // a document whose list of materials references an instrument (RSDEV-1032) must render the
    // instrument's name, identifier and a link to the RSpace entity in PDF/Word exports
    StructuredDocument anyDoc = createAnySDWithText("any");
    anyDoc.setId(1L);
    ListOfMaterials lom = new ListOfMaterials();
    lom.setName("instrument lom");
    Instrument instrument = new Instrument();
    instrument.setId(42L);
    instrument.setName("Confocal Microscope");
    lom.addMaterial(instrument, null); // instruments have no usage quantity
    anyDoc.getFields().get(0).addListOfMaterials(lom);

    ExportProcessorInput input = htmlGenerator.extractHtmlStr(anyDoc, cfg);
    String documentAsHtml = input.getDocumentAsHtml();

    assertThat(documentAsHtml).as(documentAsHtml).contains("instrument lom");
    assertThat(documentAsHtml).as(documentAsHtml).contains("INSTRUMENT");
    assertThat(documentAsHtml).as(documentAsHtml).contains("Confocal Microscope");
    assertThat(documentAsHtml).as(documentAsHtml).contains("http://test.com/globalId/IN42");
  }

  @Test
  public void testScaleImages() {
    stubDefaults();
    String html = "<img width ='1000' height = '1000'/>";
    StructuredDocument anydoc = TestFactory.createAnySDWithText(html);
    anydoc.setId(1L);
    ExportToFileConfig cfg = makeConfig();
    ExportProcessorInput documentData = htmlGenerator.extractHtmlStr(anydoc, cfg);
    // default sclae factor = 67.3% from page width to A4
    assertThat(documentData.getDocumentAsHtml()).contains("width=\"673\"");
    assertThat(documentData.getDocumentAsHtml()).contains("height=\"673\"");

    // this is 69.2% scaling
    cfg.setPageSize("LETTER");
    documentData = htmlGenerator.extractHtmlStr(anydoc, cfg);

    assertThat(documentData.getDocumentAsHtml()).contains("width=\"692\"");
    assertThat(documentData.getDocumentAsHtml()).contains("height=\"692\"");
  }

  @Test
  public void testEmbedIframeFragment() {
    stubDefaults();
    String html = "iframe: <iframe src='https://dummy.source/a?b=c&d=e'/>";
    StructuredDocument anydoc = TestFactory.createAnySDWithText(html);
    anydoc.setId(1L);
    ExportToFileConfig cfg = makeConfig();
    ExportProcessorInput documentData = htmlGenerator.extractHtmlStr(anydoc, cfg);
    assertThat(documentData.getDocumentAsHtml())
        .as("unexpected content: " + documentData.getDocumentAsHtml())
        .contains(
            "iframe:\n"
                + "  <p><i>&lt;embedded code from <a"
                + " href=\"https://dummy.source/a?b=c&amp;d=e\">"
                + "https://dummy.source/a?b=c&amp;d=e</a>&gt;</i></p>");
  }

  @Test
  void eachFieldKeepsItsOwnWorkflowRowWhenRowsOfDifferentFieldsAreEqual() {
    stubDefaults();
    RSForm form = new RSForm("form", "desc", createAnyUser("user"));
    List<String> fieldNames = List.of("firstField", "secondField");
    for (int i = 0; i < fieldNames.size(); i++) {
      TextFieldForm fieldForm = new TextFieldForm();
      fieldForm.setName(fieldNames.get(i));
      fieldForm.setColumnIndex(i);
      form.addFieldForm(fieldForm);
    }
    StructuredDocument doc = createAnySD(form);
    doc.setId(1L);
    doc.getFields().get(0).setId(1L);
    doc.getFields().get(1).setId(2L);
    ExternalWorkFlowData field1Data = workFlowData(1L);
    ExternalWorkFlowData field2Data = workFlowData(2L);
    assertEquals(field1Data, field2Data);
    when(externalWorkFlowDataManagerMock.findAllExternalWorkFlowDataForFieldsAndServiceType(
            ExternalService.GALAXY, List.of(1L, 2L)))
        .thenReturn(List.of(field1Data, field2Data));
    when(externalWorkflowHtmlGeneratorMock.getHtmlForExternalWorkflowData(anySet()))
        .thenAnswer(
            invocation ->
                invocation.<Set<ExternalWorkFlowData>>getArgument(0).stream()
                    .map(data -> "<p>workflow-of-field-" + data.getRspacecontainerid() + "</p>")
                    .collect(Collectors.joining()));

    String html = htmlGenerator.extractHtmlStr(doc, makeConfig()).getDocumentAsHtml();

    assertThat(html)
        .containsSubsequence(
            "firstField", "workflow-of-field-1", "secondField", "workflow-of-field-2");
  }

  private static ExternalWorkFlowData workFlowData(long fieldId) {
    return ExternalWorkFlowTestMother.getBuilderWithNonNullValuesSet()
        .rspacecontainerId(fieldId)
        .rspacedataid(10L)
        .extId("sameExtId")
        .build();
  }

  /** Tests that XSS doesn't work in the document's name & field names on export / preview */
  @Test
  public void testHtmlEscaping() {
    stubDefaults();
    RSForm form = new RSForm("form", "desc", createAnyUser("user"));
    TextFieldForm fieldForm = new TextFieldForm();
    fieldForm.setName("<img src='' onerror='alert(1);'>");
    fieldForm.setDefaultValue("hmmm");
    form.addFieldForm(fieldForm);
    StructuredDocument doc = createAnySD(form);
    doc.setId(1L);
    doc.setName("<img src='' onerror='alert(2);'>name with special html chars &∅∈∌");
    ExportToFileConfig cfg = makeConfig();
    ExportProcessorInput documentData = htmlGenerator.extractHtmlStr(doc, cfg);
    String data = documentData.getDocumentAsHtml();
    assertThat(data).doesNotContain("<img");
    // Additional checks to be sure the data wasn't just thrown out completely
    assertThat(data).contains("&lt;img");
    assertThat(data).contains("alert(1)");
    assertThat(data).contains("alert(2)");
    // html chars in name escaped
    assertThat(data).doesNotContain("special html chars &∅∈∌");
    assertThat(data)
        .as("unexpected:" + data)
        .contains("special html chars &amp;amp;&amp;empty;&amp;isin;∌");
  }

  @Test
  // rspac-2486
  public void testEmptyColRowSpanStripping() {

    assertThat(HTML_WITH_EMPTY_COLSPAN).contains("colspan=\"\"");
    assertThat(HTML_WITH_EMPTY_COLSPAN).contains("rowspan=\"\"");
    Document jsoupDoc = Jsoup.parse(HTML_WITH_EMPTY_COLSPAN);
    htmlGenerator.preProcess(jsoupDoc);
    String htmlStr = jsoupDoc.html();

    assertThat(htmlStr).doesNotContain("colspan=\"\"");
    assertThat(htmlStr).doesNotContain("rowspan=\"\"");
    assertThat(htmlStr).contains("rowspan=\"3\"");
    assertThat(htmlStr).contains("colspan=\"2\"");
  }

  @Test
  public void choiceFieldsPrintCorrectly() {
    stubDefaults();
    ChoiceFieldForm choiceFieldForm = new ChoiceFieldForm();
    choiceFieldForm.setName("A choice name");
    choiceFieldForm.setChoiceOptions("fieldChoices=a&fieldChoices=b&fieldChoices=c");
    choiceFieldForm.setDefaultChoiceOption("fieldSelectedChoices=a&fieldSelectedChoices=b");
    RSForm form = new RSForm("form", "desc", createAnyUser("user"));
    form.setFieldForms(List.of(choiceFieldForm));

    StructuredDocument structuredDocument = createAnySD(form);
    structuredDocument.setId(1L);
    ExportToFileConfig config = makeConfig();

    ExportProcessorInput exportProcessorInput =
        htmlGenerator.extractHtmlStr(structuredDocument, config);
    String html = exportProcessorInput.getDocumentAsHtml();

    assertThat(html)
        .as("html doesn't contain selected choices 'a, b'. html is: " + html)
        .contains("<p>a, b</p>");
    assertThat(html)
        .as(
            "html incorrectly contains 'fieldSelectedChoices=' which should be stripped. html is: "
                + html)
        .doesNotContain("fieldSelectedChoices=");
    assertThat(html)
        .as("html incorrectly contains 'fieldChoices=' which should be stripped. html is: " + html)
        .doesNotContain("fieldChoices=");
  }

  /* an empty stored URL is a DOI published before it was stored; an empty type is a legacy row */
  @ParameterizedTest
  @CsvSource({
    "IGSN_DATACITE, 10.82316/abc, findable, https://doi.org/10.82316/abc,"
        + " https://doi.org/10.82316/abc, igsn",
    "PIDINST_DATACITE, 10.82316/xyz, findable, https://doi.org/10.82316/xyz,"
        + " https://doi.org/10.82316/xyz, pidinst",
    "PIDINST_B2INST, d4mwx-bfd89, accepted, http://hdl.handle.net/21.T11975/d4mwx-bfd89,"
        + " http://hdl.handle.net/21.T11975/d4mwx-bfd89, pidinst",
    "IGSN_DATACITE, 10.82316/old, findable, , https://doi.org/10.82316/old, igsn",
    ", 10.82316/legacy, findable, , https://doi.org/10.82316/legacy, igsn"
  })
  void listOfMaterialsLinksToThePublicUrlLabelledByIdentifierType(
      IdentifierType type,
      String value,
      String state,
      String storedUrl,
      String publicUrl,
      String label) {
    stubDefaults();
    StructuredDocument doc = docListingInstrumentWith(identifier(type, value, state, storedUrl));

    ExportProcessorInput input = htmlGenerator.extractHtmlStr(doc, cfg);

    String html = input.getDocumentAsHtml();
    assertThat(html).as(html).contains(label + ": <a href=\"" + publicUrl + "\">");
    assertEquals(Set.of(publicUrl), input.getIgsnInventoryLinkedItems());
  }

  @Test
  void pidinstStillUnderReviewIsNotLinked() {
    stubDefaults();
    StructuredDocument doc =
        docListingInstrumentWith(
            identifier(IdentifierType.PIDINST_B2INST, "d4mwx-bfd89", "submitted", null));

    ExportProcessorInput input = htmlGenerator.extractHtmlStr(doc, cfg);

    String html = input.getDocumentAsHtml();
    assertThat(html)
        .as(html)
        .contains("Confocal Microscope")
        .doesNotContain("pidinst:")
        .doesNotContain("igsn:");
    assertThat(input.getIgsnInventoryLinkedItems()).isEmpty();
  }

  /* A linked identifier's public URL is built from a third-party registry's record. */
  @Test
  void publicUrlIsEscapedInTheExportedLink() {
    stubDefaults();
    String hostileUrl = "https://hdl.handle.net/21.T11975/a\"onmouseover=\"alert(1)";
    StructuredDocument doc =
        docListingInstrumentWith(
            identifier(IdentifierType.PIDINST_B2INST, "21.T11975/a", "accepted", hostileUrl));

    ExportProcessorInput input = htmlGenerator.extractHtmlStr(doc, cfg);

    Document parsed = Jsoup.parse(input.getDocumentAsHtml());
    assertNull(parsed.selectFirst("a[onmouseover]"));
    assertThat(parsed.select("a").eachAttr("href")).contains(hostileUrl);
    assertEquals(Set.of(hostileUrl), input.getIgsnInventoryLinkedItems());
  }

  private StructuredDocument docListingInstrumentWith(DigitalObjectIdentifier identifier) {
    StructuredDocument anyDoc = createAnySDWithText("any");
    anyDoc.setId(1L);
    ListOfMaterials lom = new ListOfMaterials();
    lom.setName("instrument lom");
    Instrument instrument = new Instrument();
    instrument.setId(42L);
    instrument.setName("Confocal Microscope");
    instrument.addIdentifier(identifier);
    lom.addMaterial(instrument, null);
    anyDoc.getFields().get(0).addListOfMaterials(lom);
    return anyDoc;
  }

  private static DigitalObjectIdentifier identifier(
      IdentifierType type, String value, String state, String publicUrl) {
    DigitalObjectIdentifier doi = new DigitalObjectIdentifier(value, "a title");
    doi.setType(type);
    doi.setState(state);
    if (publicUrl != null) {
      doi.addOtherData(IdentifierOtherProperty.PUBLIC_URL, publicUrl);
    }
    return doi;
  }
}
