package com.researchspace.service.archive.export;

import com.researchspace.archive.ArchivalField;
import com.researchspace.archive.ArchiveExternalWorkFlowData;
import com.researchspace.linkedelements.FieldElementLinkPair;
import com.researchspace.linkedelements.FieldElementLinkPairs;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData;
import com.researchspace.service.archive.export.externalWorkFlow.LinkableExternalWorkFlowData;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.Set;
import org.apache.commons.io.FileUtils;

/** Exports ExternalWorkFlow data associated with an RSpace Field in a Structured Doc. */
public class ExternalWorkFlowExporter extends AbstractFieldExporter<LinkableExternalWorkFlowData> {

  public ExternalWorkFlowExporter(FieldExporterSupport support) {
    super(support);
  }

  /**
   * External workflow data linked to a field will be written to the export xml.
   *
   * <p>Any associated data will also be included in the export (if it exists - data can be deleted
   * independently of the External Workflow records of its use)
   *
   * @param externalWorkFlowData the workflow data linked to this field, for all external services
   */
  public void addExternalWorkflowDataToExport(
      FieldExportContext fieldExportContext, Set<ExternalWorkFlowData> externalWorkFlowData) {
    FieldElementLinkPairs<LinkableExternalWorkFlowData> externalWorkFlowDataLinks =
        new FieldElementLinkPairs<>(LinkableExternalWorkFlowData.class);
    for (ExternalWorkFlowData data : externalWorkFlowData) {
      externalWorkFlowDataLinks.add(
          new FieldElementLinkPair<>(new LinkableExternalWorkFlowData(data), ""));
    }
    for (FieldElementLinkPair<LinkableExternalWorkFlowData> linkableExternalWorkFlowDataPair :
        externalWorkFlowDataLinks.getPairs()) {
      fieldExportContext
          .getExportRecordList()
          .getExternalWorkFlows()
          .add(linkableExternalWorkFlowDataPair.getElement().getExternalWorkflowData());
      export(fieldExportContext, linkableExternalWorkFlowDataPair);
    }
  }

  @Override
  void createFieldArchiveObject(
      LinkableExternalWorkFlowData item, String archiveLink, FieldExportContext context) {
    ArchivalField archiveField = context.getArchiveField();
    ArchiveExternalWorkFlowData aEWFMeta =
        new ArchiveExternalWorkFlowData(item, archiveLink, archiveField);
    archiveField.addArchivalExternalWorkFlowData(aEWFMeta);
  }

  /**
   * We do not add ExternalWorkFlowData to the html of the field Therefore this just returns the
   * original html of the field unmodified
   */
  @Override
  String doUpdateLinkText(
      FieldElementLinkPair<LinkableExternalWorkFlowData> itemPair,
      String replacementUrl,
      FieldExportContext context) {
    return context.getArchiveField().getFieldData();
  }

  /**
   * The abstract factory being used expects this method to also copy any required resources to the
   * archive and the other implementing classes do this with EcatMedia files.
   */
  @Override
  String getReplacementUrl(FieldExportContext context, LinkableExternalWorkFlowData item)
      throws URISyntaxException, IOException {
    String nameOfGalleryFile = item.getExternalWorkflowData().getExtName();
    long mediaFileID = item.getExternalWorkflowData().getRspacedataid();
    EcatMediaFile theGalleryFileUsedInTheExternalWorkFlow =
        (EcatMediaFile) support.getRecordById(mediaFileID);
    File attachmentFile =
        support.getFileStore().findFile(theGalleryFileUsedInTheExternalWorkFlow.getFileProperty());
    support
        .getDiskSpaceChecker()
        .assertEnoughDiskSpaceToCopyFileIntoArchiveDir(attachmentFile, context.getExportFolder());
    FileUtils.copyFileToDirectory(attachmentFile, context.getRecordFolder());
    return nameOfGalleryFile;
  }
}
