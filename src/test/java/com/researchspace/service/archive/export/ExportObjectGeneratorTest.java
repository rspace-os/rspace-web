package com.researchspace.service.archive.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.archive.ArchivalField;
import com.researchspace.integrations.galaxy.service.ExternalWorkFlowTestMother;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData.ExternalService;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.ExternalWorkFlowDataManager;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class ExportObjectGeneratorTest {
  @Mock IPropertyHolder properties;
  @Mock FieldExporterSupport support;
  @Mock ExternalWorkFlowDataManager externalWorkFlowDataManager;
  @InjectMocks private ExportObjectGenerator exportObjectGenerator;
  TestFieldExporter testExporter = new TestFieldExporter();

  @Test
  public void testGetFileIdentity() {
    String filename = testExporter.getUniqueName("abc_ 'hello'");
    assertThat(filename).contains("abchello");
  }

  @Test
  public void testLinkReplacement() {

    String orgFieldContent1 =
        "<img id=\"156-102\" class=\"imageDropped\""
            + " src=\"/image/getImage/156-102/1416823077356?width=200&height=200\" alt=\"image\""
            + " width=\"250\" height=\"250\">";
    String orgFieldContent2 =
        "<img id=\"156-102\" class=\"imageDropped\""
            + " src=\"/image/getImage/156-102/1416823077356?width=200&amp;height=200\""
            + " alt=\"image\" width=\"250\" height=\"250\">";

    String linkToReplace = "/image/getImage/156-102/1416823077356?width=200&height=200";
    String testReplacement = "test";

    String expectedResult =
        "<img id=\"156-102\" class=\"imageDropped\" src=\"test\" alt=\"image\" width=\"250\""
            + " height=\"250\">";

    String result1 = testExporter.updateLink(orgFieldContent1, linkToReplace, testReplacement);
    String result2 = testExporter.updateLink(orgFieldContent2, linkToReplace, testReplacement);

    assertEquals(result1, expectedResult);
    assertEquals(result2, expectedResult);
  }

  @Test
  void workFlowDataIsLoadedOncePerServiceAndKeptForEachFieldWhenRowsAreEqual() {
    ExternalWorkFlowData field1Data = workFlowData(1L);
    ExternalWorkFlowData field2Data = workFlowData(2L);
    assertEquals(field1Data, field2Data);
    when(support.getExternalWorkFlowDataManager()).thenReturn(externalWorkFlowDataManager);
    for (ExternalService service : ExternalService.values()) {
      when(externalWorkFlowDataManager.findAllExternalWorkFlowDataForFieldsAndServiceType(
              service, List.of(1L, 2L)))
          .thenReturn(List.of(field1Data, field2Data));
    }

    Map<Long, Set<ExternalWorkFlowData>> byFieldId =
        exportObjectGenerator.findExternalWorkFlowData(
            List.of(archivalField(1L), archivalField(2L)));

    assertThat(byFieldId).containsOnlyKeys(1L, 2L);
    assertThat(byFieldId.get(1L)).singleElement().isSameAs(field1Data);
    assertThat(byFieldId.get(2L)).singleElement().isSameAs(field2Data);
    for (ExternalService service : ExternalService.values()) {
      verify(externalWorkFlowDataManager)
          .findAllExternalWorkFlowDataForFieldsAndServiceType(service, List.of(1L, 2L));
    }
  }

  private static ExternalWorkFlowData workFlowData(long fieldId) {
    return ExternalWorkFlowTestMother.getBuilderWithNonNullValuesSet()
        .rspacecontainerId(fieldId)
        .rspacedataid(10L)
        .extId("sameExtId")
        .build();
  }

  private static ArchivalField archivalField(long fieldId) {
    ArchivalField field = new ArchivalField();
    field.setFieldId(fieldId);
    return field;
  }
}
