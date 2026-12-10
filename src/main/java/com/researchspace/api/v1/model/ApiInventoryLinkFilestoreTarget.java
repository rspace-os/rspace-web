package com.researchspace.api.v1.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.researchspace.model.inventory.field.InventoryLink;
import java.util.stream.Stream;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A link target that is a file or folder inside a filestore (ADR 0016). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonPropertyOrder({"filestoreId", "remotePath", "nfsId"})
public class ApiInventoryLinkFilestoreTarget {

  private Long filestoreId;

  private String remotePath;

  /** The file's or folder's own id on the filestore, where it has one (iRODS); optional. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  private Long nfsId;

  public ApiInventoryLinkFilestoreTarget(Long filestoreId, String remotePath) {
    this(filestoreId, remotePath, null);
  }

  /** {@code <filestoreId>:<remotePath>}, the notation filestore links use in documents. */
  public String asLogicPath() {
    return filestoreId + ":" + remotePath;
  }

  /**
   * False with no filestore, for the filestore's own root, and for a path with a {@code .} or
   * {@code ..} segment, which nothing resolves.
   */
  public boolean namesAnItem() {
    String path = InventoryLink.canonicalRemotePath(remotePath);
    return filestoreId != null
        && !"/".equals(path)
        && Stream.of(path.split("/")).noneMatch(s -> s.equals(".") || s.equals(".."));
  }
}
