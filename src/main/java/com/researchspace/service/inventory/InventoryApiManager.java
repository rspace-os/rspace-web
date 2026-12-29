package com.researchspace.service.inventory;

import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.InventoryFile;
import com.researchspace.model.inventory.InventoryRecord;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.springframework.context.ApplicationEventPublisher;

public interface InventoryApiManager<T> {

  void createImagesForRecord(InventoryRecord invRecord, String base64Image, User user)
      throws IOException;

  InventoryFile saveAttachment(
      GlobalIdentifier parentOid, String originalFileName, InputStream inputStream, User user)
      throws IOException;

  void setOtherFieldsForOutgoingApiInventoryRecord(
      ApiInventoryRecordInfo recordInfo, InventoryRecord invRec, User user);

  /**
   * As {@link #setOtherFieldsForOutgoingApiInventoryRecord(ApiInventoryRecordInfo, InventoryRecord,
   * User)}, passing a list-of-materials limited-read hint to {@link
   * InventoryPermissionUtils#setPermissionsInApiInventoryRecord(ApiInventoryRecordInfo,
   * InventoryRecord, User, BooleanSupplier)}.
   *
   * @param knownLomGrantsLimitedRead true when a list of materials holding {@code invRec} is on a
   *     document the user can read
   */
  void setOtherFieldsForOutgoingApiInventoryRecord(
      ApiInventoryRecordInfo recordInfo,
      InventoryRecord invRec,
      User user,
      BooleanSupplier knownLomGrantsLimitedRead);

  ApiInventorySearchResult sortRepaginateConvertToApiInventorySearchResult(
      PaginationCriteria<InventoryRecord> pgCrit,
      List<? extends InventoryRecord> dbRecords,
      User user);

  /**
   * Converts list of found db items into inventory search result.
   *
   * @param totalHits
   * @param pageNumber
   * @param dbRecords
   * @param user current user
   * @return
   */
  ApiInventorySearchResult convertToApiInventorySearchResult(
      Long totalHits, Integer pageNumber, List<? extends InventoryRecord> dbRecords, User user);

  T getIfExists(Long id);

  /*
   * ==============
   * for testing
   * ==============
   */
  void setPublisher(ApplicationEventPublisher publisher);
}
