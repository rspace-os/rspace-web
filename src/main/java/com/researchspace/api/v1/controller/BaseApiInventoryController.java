package com.researchspace.api.v1.controller;

import static com.researchspace.core.util.MediaUtils.getContentTypeForFileExtension;
import static org.apache.commons.io.FilenameUtils.getExtension;

import com.researchspace.api.v1.model.ApiBarcode;
import com.researchspace.api.v1.model.ApiInventoryFile;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.core.util.ResponseUtil;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.FileProperty;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.service.inventory.BasketApiManager;
import com.researchspace.service.inventory.ContainerApiManager;
import com.researchspace.service.inventory.InstrumentEntityApiManager;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.service.inventory.SampleApiManager;
import com.researchspace.service.inventory.SubSampleApiManager;
import com.researchspace.service.inventory.impl.InventoryEditLockTracker;
import com.researchspace.webapp.controller.ResponseHeaders;
import jakarta.ws.rs.NotFoundException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.UriComponentsBuilder;

public class BaseApiInventoryController extends BaseApiController {

  public static final String API_INVENTORY_V1 = "/api/inventory/v1";
  public static final String SAMPLES_ENDPOINT = "/samples";
  public static final String SAMPLE_TEMPLATES_ENDPOINT = "/sampleTemplates";
  public static final String SAMPLE_REQUESTS_ENDPOINT = "/sampleRequests";
  public static final String INSTRUMENTS_ENDPOINT = "/instruments";
  public static final String INSTRUMENT_TEMPLATES_ENDPOINT = "/instrumentTemplates";
  public static final String SUBSAMPLES_ENDPOINT = "/subSamples";
  public static final String CONTAINERS_ENDPOINT = "/containers";
  public static final String SEARCH_ENDPOINT = "/search";
  public static final String BARCODES_ENDPOINT = "/barcodes";

  @Autowired
  @Qualifier("compositeFileStore")
  private FileStore fileStore;

  protected @Autowired InventoryPermissionUtils invPermissions;
  protected @Autowired InventoryEditLockTracker tracker;

  protected @Autowired InstrumentEntityApiManager instrumentApiMgr;
  protected @Autowired SampleApiManager sampleApiMgr;
  protected @Autowired SubSampleApiManager subSampleApiMgr;
  protected @Autowired ContainerApiManager containerApiMgr;
  protected @Autowired BasketApiManager basketApiMgr;

  protected UriComponentsBuilder getInventoryApiBaseURIBuilder() {
    return UriComponentsBuilder.fromUriString(getServerURL()).path(API_INVENTORY_V1);
  }

  protected void setLinksInInventoryRecordInfoList(List<? extends ApiInventoryRecordInfo> result) {
    for (ApiInventoryRecordInfo invRecInfo : result) {
      buildAndAddInventoryRecordLinks(invRecInfo);
    }
  }

  protected void buildAndAddInventoryRecordLinks(ApiInventoryRecordInfo invRecInfo) {
    invRecInfo.buildAndAddInventoryRecordLinks(getInventoryApiBaseURIBuilder());
    addFileAndBarcodeLinks(invRecInfo);
    invRecInfo.removeImageLinksForLimitedView();
  }

  /**
   * Attachment (field file) and barcode links are added controller-side rather than by the model's
   * link recursion. A nested record reached only through that recursion (e.g. the parent sample of
   * a subsample) therefore needs this called on it explicitly to gain those links.
   */
  protected void addFileAndBarcodeLinks(ApiInventoryRecordInfo invRecInfo) {
    addFileLinksForAttachments(invRecInfo);
    addBarcodeLinks(invRecInfo);
  }

  private void addFileLinksForAttachments(ApiInventoryRecordInfo recInfo) {
    List<ApiInventoryFile> allAttachments = recInfo.getAllAttachments();
    if (allAttachments != null) {
      for (ApiInventoryFile file : allAttachments) {
        addInventoryFileLink(file);
      }
    }
  }

  private void addBarcodeLinks(ApiInventoryRecordInfo recInfo) {
    if (recInfo.getBarcodes() != null) {
      for (ApiBarcode barcode : recInfo.getBarcodes()) {
        if (StringUtils.isNotBlank(barcode.getData())) { // rsinv-847
          addBarcodeImageLink(barcode);
        }
      }
    }
  }

  // helper method to stream an image direct to response, from a file identified by the FileProperty
  ResponseEntity<byte[]> doImageResponse(User user, Supplier<FileProperty> fPSupplier)
      throws IOException {

    FileProperty fileProp = fPSupplier.get();
    if (fileProp == null) {
      throw new NotFoundException("no image found");
    }
    byte[] bytes = getImageBytes(fileProp);
    final HttpHeaders headers = new HttpHeaders();
    String contentType = getContentTypeForFileExtension(getExtension(fileProp.getFileName()));
    MediaType mt = null;
    try {
      mt = MediaType.parseMediaType(contentType);
    } catch (InvalidMediaTypeException e) {
      mt = MediaType.IMAGE_PNG;
    }
    ResponseHeaders.setContentTypeAndPreventSniffing(headers, mt);
    headers.setCacheControl("max-age=" + ResponseUtil.YEAR);
    if (fileProp.getUpdateDate() != null) {
      headers.setLastModified(fileProp.getUpdateDate().getTime());
    }

    return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
  }

  private byte[] getImageBytes(FileProperty imageFileProp) throws IOException {

    Optional<FileInputStream> fis = fileStore.retrieve(imageFileProp);
    if (fis.isEmpty()) {
      /*
       * retrieve() returns empty both for a missing file and for a storage failure, such as a
       * malformed stored path. Only a resolvable path confirmed to have no file behind it is a
       * missing image; File.exists() would also be false when a parent directory is unsearchable.
       */
      File imageFile = fileStore.findFile(imageFileProp);
      if (imageFile != null && Files.notExists(imageFile.toPath())) {
        throw new NotFoundException("no image found");
      }
      throw new IOException("Could not read image file " + imageFileProp.getId());
    }
    try (FileInputStream in = fis.get()) {
      return IOUtils.toByteArray(in);
    }
  }

  protected void addInventoryFileLink(ApiInventoryFile file) {
    file.addSelfLink(buildInventoryFileLink(file, false));
    file.addEnclosureLink(buildInventoryFileLink(file, true));
  }

  private String buildInventoryFileLink(ApiInventoryFile file, boolean fileDataLink) {
    String path = FILES_ENDPOINT + "/" + file.getId() + (fileDataLink ? "/file" : "");
    return getInventoryApiBaseURIBuilder().path(path).build().encode().toUriString();
  }

  private void addBarcodeImageLink(ApiBarcode barcode) {
    barcode.addEnclosureLink(buildBarcodeLink(barcode));
  }

  /*
   * The barcode data must travel as a genuine query string. Appending "?content=..." via path()
   * encodes the "?" into the path and double-encodes the data, producing a link that never
   * resolved to an image and that Jetty 12 rejects outright as an ambiguous URI.
   */
  private String buildBarcodeLink(ApiBarcode barcode) {
    return getInventoryApiBaseURIBuilder()
        .path(BARCODES_ENDPOINT)
        .queryParam("content", "{content}")
        .queryParam("barcodeType", "QR")
        .encode()
        .buildAndExpand(barcode.getData())
        .toUriString();
  }

  protected InventoryRecord assertUserCanEditInventoryRecord(
      GlobalIdentifier recordOid, User user) {
    switch (recordOid.getPrefix()) {
      case SA:
        return sampleApiMgr.assertUserCanEditSample(recordOid.getDbId(), user);
      case IT:
        return sampleApiMgr.assertUserCanEditSampleTemplate(recordOid.getDbId(), user);
      case SS:
        return subSampleApiMgr.assertUserCanEditSubSample(recordOid.getDbId(), user);
      case IC:
        return containerApiMgr.assertUserCanEditContainer(recordOid.getDbId(), user);
      case IN:
        return instrumentApiMgr.assertUserCanEditInstrument(recordOid.getDbId(), user);
      case NT:
        return instrumentApiMgr.assertUserCanEditInstrumentTemplate(recordOid.getDbId(), user);
      case SF:
        return instrumentApiMgr.assertUserCanEditInventoryEntityField(recordOid.getDbId(), user);
      default:
        throw new IllegalArgumentException(
            getMessage(
                "errors.inventory.globalId.unsupportedType",
                new Object[] {recordOid.getIdString()}));
    }
  }

  protected InventoryRecord assertUserCanReadInventoryRecord(
      GlobalIdentifier recordOid, User user) {
    switch (recordOid.getPrefix()) {
      case SA:
        return sampleApiMgr.assertUserCanReadSample(recordOid.getDbId(), user);
      case IT:
        return sampleApiMgr.assertUserCanReadSampleTemplate(recordOid.getDbId(), user);
      case SS:
        return subSampleApiMgr.assertUserCanReadSubSample(recordOid.getDbId(), user);
      case IC:
        return containerApiMgr.assertUserCanReadContainer(recordOid.getDbId(), user);
      case IN:
        return instrumentApiMgr.assertUserCanReadInstrument(recordOid.getDbId(), user);
      case NT:
        return instrumentApiMgr.assertUserCanReadInstrumentTemplate(recordOid.getDbId(), user);
      case SF:
        return instrumentApiMgr.assertUserCanReadInventoryEntityField(recordOid.getDbId(), user);
      default:
        throw new IllegalArgumentException(
            getMessage(
                "errors.inventory.globalId.unsupportedType",
                new Object[] {recordOid.getIdString()}));
    }
  }
}
