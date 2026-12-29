package com.researchspace.service.archive.export;

import static org.mockito.Mockito.verifyNoInteractions;

import com.researchspace.archive.ImmutableExportRecordList;
import com.researchspace.archive.model.IArchiveExportConfig;
import java.io.File;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ExternalWorkFlowExporterTest {

  @Mock FieldExporterSupport support;
  @Mock IArchiveExportConfig config;
  @Mock ImmutableExportRecordList exportRecordList;

  @Test
  void fieldWithoutWorkFlowDataExportsNothingAndQueriesNothing() {
    FieldExportContext context =
        new FieldExportContext(new File("record"), new File("export"), config, exportRecordList);

    new ExternalWorkFlowExporter(support).addExternalWorkflowDataToExport(context, Set.of());

    verifyNoInteractions(support, exportRecordList);
  }
}
