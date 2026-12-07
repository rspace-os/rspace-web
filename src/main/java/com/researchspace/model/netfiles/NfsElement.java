package com.researchspace.model.netfiles;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.researchspace.model.IFieldLinkableElement;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.field.LocalizedIllegalArgumentException;
import java.io.Serializable;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.math.NumberUtils;

/**
 * This does not correspond to a DB entity - we do not store individual links to external filesystem
 * files, so ID is an invention based on hashcode of filestore ID and the path, which should be
 * unique in most cases.
 */
@Data
@NoArgsConstructor
public class NfsElement implements IFieldLinkableElement, Serializable {

  private static final long serialVersionUID = -2900833776423439208L;

  // DOTALL: a file name may hold line separators, which S3 keys allow
  public static final Pattern ExpectedLinkFormat = Pattern.compile("\\d+:/?.+", Pattern.DOTALL);
  private static final String NFS_ELEMENT_LINK_FORMAT = "%d:%s";

  public static final String FULL_PATH_DATA_ATTR_NAME = "data-fullpath";
  public static final String LINKTYPE_FILE = "file";
  public static final String LINKTYPE_DIR = "directory";

  /** Get the filestore ID that contains this file resource */
  private Long fileStoreId;

  /** The identifier in the actual net file store, e.g. iRODS DATA_ID */
  private Long nfsId;

  private String path;
  private String linkType = LINKTYPE_FILE;

  public NfsElement(Long fileStoreId, String relPath) {
    this.fileStoreId = fileStoreId;
    this.path = relPath;
  }

  /**
   * Parses a link value written by {@link #toString()}, {@code fileStoreId:relativePath}.
   *
   * @return the link with its file store id and path, which may itself hold colons and line breaks,
   *     or empty if the value is not in that format or the id is not a positive {@code long}
   */
  public static Optional<NfsElement> fromLink(String link) {
    if (link == null || !ExpectedLinkFormat.matcher(link).matches()) {
      return Optional.empty();
    }
    String[] parts = link.split(":", 2);
    long fileStoreId = NumberUtils.toLong(parts[0], 0);
    return fileStoreId > 0 ? Optional.of(new NfsElement(fileStoreId, parts[1])) : Optional.empty();
  }

  @Override
  @JsonIgnore
  public Long getId() {
    return (long) fileStoreId.hashCode() + path.hashCode();
  }

  @Override
  @JsonIgnore
  public GlobalIdentifier getOid() {
    return new GlobalIdentifier(GlobalIdPrefix.NF, getId());
  }

  /**
   * Sets whether this link represents a file or directory.
   *
   * @param linkType {@link #LINKTYPE_FILE} or {@link #LINKTYPE_DIR}
   * @throws IllegalArgumentException if {@code linkType} is not a supported link type
   */
  public void setLinkType(String linkType) {
    if (!LINKTYPE_FILE.equals(linkType) && !LINKTYPE_DIR.equals(linkType)) {
      throw new LocalizedIllegalArgumentException("validation.netFile.linkTypeInvalid", linkType);
    }
    this.linkType = linkType;
  }

  @JsonIgnore
  public boolean isFolderLink() {
    return LINKTYPE_DIR.equals(linkType);
  }

  public String toString() {
    return String.format(NFS_ELEMENT_LINK_FORMAT, fileStoreId, path);
  }
}
