package com.researchspace.service;

import com.researchspace.model.EcatAudio;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatVideo;
import com.researchspace.model.FileProperty;
import com.researchspace.model.User;
import com.researchspace.model.record.ImportOverride;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Factory methods for creating media document objects */
public interface IMediaFactory {

  /**
   * Generates an EcatDocumentFile.
   *
   * @param user A User that owns the EcatDocumentFile
   * @param fprop A FileProperty that refers to the file stored in the filestore
   * @param extensionType A String with the extension of the file
   * @param documentType A String with Document or Miscellaneous as a value
   * @param fileName A String with the filename
   * @return A EcatDocumentFile
   */
  EcatDocumentFile generateEcatDocument(
      User user,
      FileProperty fprop,
      String extensionType,
      String documentType,
      String fileName,
      ImportOverride override);

  /**
   * Generates an EcatAudio.
   *
   * @param user A User that owns the EcatAudio
   * @param fprop A FileProperty that refers to the file stored in the filestore
   * @param extensionType A String with the extension of the file
   * @param filename A String with the filename
   * @return A EcatAudio
   */
  EcatAudio generateEcatAudio(
      User user,
      FileProperty fprop,
      String extensionType,
      String filename,
      ImportOverride override);

  /**
   * Generates an EcatVideo.
   *
   * @param user A User that owns the Ecatvideo
   * @param fprop A FileProperty that refers to the file stored in the filestore
   * @param extensionType A String with the extension of the file
   * @param filename A String with the filename
   * @param override
   * @return A EcatVideo
   */
  EcatVideo generateEcatVideo(
      User user,
      FileProperty fprop,
      String extensionType,
      String filename,
      ImportOverride override);

  /**
   * Generates an EcatImage and its ImageThumbnailed and imageResized if it is needed.
   *
   * @param user A User that owns the EcatImage
   * @param fprop A FileProperty that refers to the file stored in the filestore
   * @param tempFile A File of the image it will save
   * @param extensionType A String with the extension of the file
   * @param filename A String with the filename
   * @param override - nullable
   * @return A EcatImage
   * @throws IOException
   */
  EcatImage generateEcatImage(
      User user,
      FileProperty fprop,
      File tempFile,
      String extensionType,
      String filename,
      ImportOverride override)
      throws IOException;

  /**
   * As {@link #generateEcatImage(User, FileProperty, File, String, String, ImportOverride)}, but
   * when the image is a TIFF too large to convert, builds its working image and thumbnail from
   * {@code tiffPreview} instead of the generic "no preview" placeholder. Smaller TIFFs are
   * converted as usual and the preview is ignored.
   *
   * @param tiffPreview nullable; an image file (such as a PNG exported from the TIFF) showing the
   *     same picture. If null or unreadable, the placeholder is used.
   */
  EcatImage generateEcatImage(
      User user,
      FileProperty fprop,
      File tempFile,
      String extensionType,
      String filename,
      ImportOverride override,
      File tiffPreview)
      throws IOException;

  /**
   * Generates an EcatChemistryFile and its ImageThumbnailed and imageResized if it is needed.
   *
   * @param user A User that owns the EcatChemistryFile
   * @param fprop A FileProperty that refers to the file stored in the filestore
   * @param extensionType A String with the extension of the file
   * @param filename A String with the filename
   * @param override
   * @return A EcatImage
   * @throws IOException
   */
  EcatChemistryFile generateEcatChemistryFile(
      User user, FileProperty fprop, String extensionType, String filename, ImportOverride override)
      throws IOException;

  void updateEcatImageWithUploadedFileDetails(
      EcatImage ecatImage, File imageFile, FileProperty fProp, String extension)
      throws IOException, FileNotFoundException;

  /**
   * Getter for max image in memory size allowed for tiff conversion
   *
   * @return
   */
  Long getMaxImageMemorySize();

  /**
   * Given a filename such as "myDocument.docx" retrieves the bytes of an icon for that file suffix
   * 'docx.png', if it exists. If there is no icon, returns
   * EcatMediaFactory.DEFAULT_GALLERY_ICON_PNG (shows a question mark)
   *
   * @param filename
   * @return
   * @throws IOException if no icon can be loaded. This unlikely as the fallback icon is always
   *     present
   */
  byte[] getFileSuffixIcon(String filename) throws IOException;
}
