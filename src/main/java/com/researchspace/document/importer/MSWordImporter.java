package com.researchspace.document.importer;

import static com.researchspace.core.util.MediaUtils.IMAGES_MEDIA_FLDER_NAME;
import static org.apache.commons.io.FilenameUtils.getExtension;
import static org.apache.commons.io.filefilter.FileFilterUtils.suffixFileFilter;

import com.researchspace.core.util.IoUtils;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.ConvertibleFile;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.model.User;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.service.DocumentAlreadyEditedException;
import com.researchspace.service.FolderManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.filefilter.FileFilterUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

/** Generates an RSpace document from an incoming Word file */
@Slf4j
public class MSWordImporter implements ExternalFileImporter {

  public void setFolderMgr(FolderManager folderMgr) {
    this.folderMgr = folderMgr;
  }

  private final DocumentConversionService converter;

  public MSWordImporter(DocumentConversionService dcs) {
    this.converter = dcs;
  }

  @Autowired private RSpaceDocumentCreator creator;
  @Autowired private FolderManager folderMgr;

  public void setCreator(RSpaceDocumentCreator creator) {
    this.creator = creator;
  }

  static class TempConverterData {
    File tempFolder;
    File inputFile;
    String origDocName;

    File findHtml() {
      return FileUtils.listFiles(
              tempFolder,
              FileFilterUtils.and(
                  suffixFileFilter("html"),
                  FileFilterUtils.fileFileFilter(),
                  FileFilterUtils.notFileFilter(
                      FileFilterUtils.nameFileFilter(inputFile.getName()))),
              null)
          .iterator()
          .next();
    }
  }

  @Override
  public BaseRecord create(
      InputStream wordFile, User user, Folder targetFolder, Folder imageFolder, String originalName)
      throws IOException {
    TempConverterData converted = doConversion(wordFile, originalName);
    try {
      HTMLContentProvider htmlProvider =
          new HTMLContentProvider(converted.tempFolder, converted.findHtml());
      // create default image folder if one not already specified
      if (htmlProvider.hasImages() && imageFolder == null) {
        imageFolder =
            folderMgr.createGallerySubfolder(converted.origDocName, IMAGES_MEDIA_FLDER_NAME, user);
      }
      return creator.create(htmlProvider, targetFolder, imageFolder, converted.origDocName, user);
    } finally {
      deleteTempFolder(converted.tempFolder);
    }
  }

  @Override
  public BaseRecord replace(InputStream wordFile, User user, Long toReplaceID, String originalName)
      throws IOException, DocumentAlreadyEditedException {
    TempConverterData converted = doConversion(wordFile, originalName);
    try {
      return creator.replace(
          toReplaceID,
          new HTMLContentProvider(converted.tempFolder, converted.findHtml()),
          converted.origDocName,
          user);
    } finally {
      deleteTempFolder(converted.tempFolder);
    }
  }

  private TempConverterData doConversion(InputStream wordFile, String originalName)
      throws IOException {
    final String origDocName = FilenameUtils.getBaseName(originalName);
    // this is needed so that folders don't have spaces in names,  this breaks the aspose command
    // line
    String origDocNameNoSpaces = StringUtils.replaceChars(origDocName, " ", "");
    Path secureTempDir = IoUtils.createOrGetSecureTempDirectory();
    File tempFolder = Files.createTempDirectory(secureTempDir, origDocNameNoSpaces).toFile();
    File tempFile;
    File tempOutfile;
    try {
      // the input sits inside the conversion folder, so one delete removes both
      tempFile = File.createTempFile("origDocName", "." + getExtension(originalName), tempFolder);
      try (FileOutputStream tempFos = new FileOutputStream(tempFile)) {
        IOUtils.copy(wordFile, tempFos);
      }
      tempOutfile = File.createTempFile("word", ".html", tempFolder);
    } catch (IOException | RuntimeException e) {
      deleteTempFolder(tempFolder);
      throw e;
    }
    ConversionResult result;
    try {
      result = converter.convert(new ConvertibleFile(tempFile), "html", tempOutfile);
    } catch (UnsupportedOperationException e) {
      // no converter accepted the file, so no worker was started
      deleteTempFolder(tempFolder);
      throw e;
    }
    if (!result.isSuccessful()) {
      // The folder is kept after a failed result or any exception: an async conversion that the
      // caller gave up on (AsyncDocumentConverterService) may still be reading or writing it.
      throw new IllegalStateException(result.getErrorMsg());
    }
    TempConverterData data = new TempConverterData();
    data.origDocName = origDocName;
    data.tempFolder = tempFolder;
    data.inputFile = tempFile;
    return data;
  }

  private void deleteTempFolder(File tempFolder) {
    try {
      FileUtils.deleteDirectory(tempFolder);
    } catch (IOException e) {
      log.warn("Could not delete temporary Word import folder {}", tempFolder, e);
    }
  }
}
