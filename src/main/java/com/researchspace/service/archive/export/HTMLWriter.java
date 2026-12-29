package com.researchspace.service.archive.export;

import static com.researchspace.core.util.imageutils.ImageUtils.TIFF_EXTENSIONS;

import com.researchspace.archive.ArchivalGalleryMetadata;
import com.researchspace.archive.ArchivalNfsFile;
import com.researchspace.archive.ArchiveUtils;
import com.researchspace.export.externalworkflows.ExternalWorkflowHtmlGenerator;
import com.researchspace.export.stoichiometry.StoichiometryHtmlGenerator;
import com.researchspace.model.record.Record;
import com.researchspace.service.LocaleBoundMessages;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserLocaleService;
import com.researchspace.service.impl.LocaleAwareDateTool;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.io.FileUtils;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.spring.VelocityEngineUtils;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

public class HTMLWriter implements ExportObjectWriter {

  @Autowired private VelocityEngine velocity;
  Logger logger = LoggerFactory.getLogger(HTMLWriter.class);
  @Autowired private StoichiometryHtmlGenerator stoichiometryHtmlGenerator;
  @Autowired private ExternalWorkflowHtmlGenerator externalWorkflowHtmlGenerator;
  @Autowired private MessageSourceUtils messages;
  @Autowired private UserLocaleService userLocaleService;

  @Override
  public void writeExportObject(File outputFile, ExportedRecord exported) {
    String msg = renderHTML(exported);
    try {
      FileUtils.writeStringToFile(outputFile, msg, "UTF-8");
    } catch (IOException e) {
      logger.error("Error writing XML files: " + e.getMessage());
      if (e.getCause() != null) {
        logger.error("Underlying cause: " + e.getCause().getMessage());
      }
      throw new ExportFailureException(e.getMessage());
    }
  }

  // the exporter reports which record failed
  private String renderHTML(ExportedRecord exported) {
    String msg = null;
    try {
      if (exported.getArchivedRecord() != null) {
        msg = createDocumentHTML(exported);
      } else if (exported.getArchivedMedia() != null) {
        msg = createMediaHTML(exported);
      }
    } catch (RuntimeException e) {
      throw new ExportFailureException("Could not render the export HTML", e);
    }
    if (msg == null) {
      throw new ExportFailureException("Nothing to render as export HTML");
    }
    return msg;
  }

  private String createMediaHTML(ExportedRecord exported) {
    ArchivalGalleryMetadata mediadata = exported.getArchivedMedia();
    Map<String, Object> velocityModel = new HashMap<String, Object>();
    velocityModel.put("document", mediadata);

    if (exported.getExportedRecord().isImage()) {
      velocityModel.put("isImage", true);
    }

    velocityModel.put("date", new LocaleAwareDateTool(userLocaleService.getLocale()));
    velocityModel.put("msg", new LocaleBoundMessages(messages, userLocaleService.getLocale()));
    addParentLink(velocityModel, exported.getExportedRecord());
    addTiffLinks(exported, velocityModel);
    String msg =
        VelocityEngineUtils.mergeTemplateIntoString(
            velocity, "mediaView.vm", "UTF-8", velocityModel);
    return msg;
  }

  private String createDocumentHTML(ExportedRecord exported) {
    Map<String, Object> velocityModel = new HashMap<String, Object>();
    velocityModel.put("document", exported.getArchivedRecord());
    velocityModel.put("date", new LocaleAwareDateTool(userLocaleService.getLocale()));
    velocityModel.put("msg", new LocaleBoundMessages(messages, userLocaleService.getLocale()));
    // get all nfsFiles in the document from all fields, to add as footer: RSPAC-1354
    List<ArchivalNfsFile> nfsFiles = new ArrayList<>();
    if (exported.getArchivedRecord() != null) {
      nfsFiles = exported.getArchivedRecord().getAllDistinctNfsElements();
    }
    velocityModel.put("nfsFiles", nfsFiles);
    velocityModel.put("externalWorkflowHtmlGenerator", externalWorkflowHtmlGenerator);

    Record exportedRcd = exported.getExportedRecord();
    addParentLink(velocityModel, exportedRcd);

    String htmlExtracted =
        VelocityEngineUtils.mergeTemplateIntoString(
            velocity, "documentView.vm", "UTF-8", velocityModel);
    org.jsoup.nodes.Document jsoupDoc = Jsoup.parse(htmlExtracted);
    jsoupDoc = ImageFieldExporter.addImageAltToImages(jsoupDoc);
    htmlExtracted = ImageFieldExporter.resizeChemImages(jsoupDoc).html();
    if (htmlExtracted.contains("data-stoichiometry-table")) {
      htmlExtracted =
          stoichiometryHtmlGenerator.addStoichiometryLinks(
              htmlExtracted, exported.getExportedRecord().getOwner());
    }
    return htmlExtracted;
  }

  // adds info about original tiff files if these are in media file's export folder.
  private void addTiffLinks(ExportedRecord exported, Map<String, Object> velocityModel) {
    File outFolder = exported.getRecordFolder();
    Collection<File> files =
        FileUtils.listFiles(outFolder, TIFF_EXTENSIONS.toArray(new String[0]), false);
    velocityModel.put("tiffs", files);
  }

  private void addParentLink(Map<String, Object> velocityModel, Record exportedRcd) {
    String parentLinkFile = ArchiveUtils.getFolderIndexName(exportedRcd.getOwnerParent().get());
    velocityModel.put("parentRef", parentLinkFile);
  }
}
