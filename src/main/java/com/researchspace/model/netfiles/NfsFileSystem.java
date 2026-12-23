package com.researchspace.model.netfiles;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Transient;
import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import lombok.Setter;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.annotations.CacheConcurrencyStrategy;

/** Entity class storing external net file system details */
@Entity
@Setter
@org.hibernate.annotations.Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
public class NfsFileSystem implements Serializable {

  private static final long serialVersionUID = 1405744614537665778L;

  private Long id;
  private String name; // user-friendly name of the file system
  private String url; // filesystem url (may start with smb:// or sftp://)

  private NfsClientType clientType;
  private NfsAuthenticationType authType;

  // options are stored as string in the database
  private LinkedHashMap<String, String> clientOptions = new LinkedHashMap<>();
  private LinkedHashMap<String, String> authOptions = new LinkedHashMap<>();

  private boolean disabled; // is the system available for users

  // per-filesystem ACLs, only consulted when authType == NONE (server-wide creds);
  // value '*' means everyone, NULL/empty means nobody, otherwise comma-separated usernames.
  private String readAllowlist;
  private String writeAllowlist;

  public NfsFileSystem() {}

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getUrl() {
    return url;
  }

  @Enumerated(EnumType.STRING)
  public NfsClientType getClientType() {
    return clientType;
  }

  @Transient
  public boolean fileSystemRequiresUserRootDirs() {
    return "true".equals(getClientOption(NfsFileSystemOption.USER_DIRS_REQUIRED));
  }

  /**
   * Whether this is an iRODS file system reached through the zone's iRODS HTTP API rather than
   * Jargon. Not named as a getter: the entity is mapped through its getters and serialised to the
   * sysadmin page.
   */
  @Transient
  public boolean usesIrodsHttpApi() {
    return NfsClientType.IRODS.equals(clientType)
        && "HTTP".equals(getClientOption(NfsFileSystemOption.IRODS_CONNECTOR));
  }

  @Lob
  public String getClientOptions() {
    return convertOptionsMapToString(clientOptions);
  }

  public void setClientOptions(String clientOptionsString) {
    putOptionsFromStringToMap(clientOptions, clientOptionsString);
  }

  @Enumerated(EnumType.STRING)
  public NfsAuthenticationType getAuthType() {
    return authType;
  }

  @Lob
  public String getAuthOptions() {
    return convertOptionsMapToString(authOptions);
  }

  public void setAuthOptions(String authOptionsString) {
    putOptionsFromStringToMap(authOptions, authOptionsString);
  }

  public boolean isDisabled() {
    return disabled;
  }

  @Transient
  public boolean isEnabled() {
    return !disabled;
  }

  @Column(length = 4000)
  public String getReadAllowlist() {
    return readAllowlist;
  }

  @Column(length = 4000)
  public String getWriteAllowlist() {
    return writeAllowlist;
  }

  // for managing client options
  @Transient
  public String getClientOption(NfsFileSystemOption option) {
    return clientOptions.get(option.toString());
  }

  /**
   * Whether users may upload files from their computer into this file system's filestores. S3 only:
   * the numbered-name retry needs a backend that refuses a taken name instead of overwriting it.
   */
  public boolean directUploadEnabled() {
    return !isDisabled()
        && getClientType() == NfsClientType.S3
        && "true".equals(getClientOption(NfsFileSystemOption.S3_DIRECT_UPLOAD_ENABLED));
  }

  /**
   * Whether uploads may ask S3 to refuse a name that is already taken. AWS always honours this;
   * some S3-compatible stores reject the request, so their sysadmin can turn it off.
   */
  public boolean s3ConditionalWritesEnabled() {
    return StringUtils.startsWith(getUrl(), "aws::")
        || !"false".equals(getClientOption(NfsFileSystemOption.S3_CONDITIONAL_WRITES_ENABLED));
  }

  public void setClientOption(NfsFileSystemOption option, String value) {
    clientOptions.put(option.toString(), value);
  }

  // for managing authorisation options
  @Transient
  public String getAuthOption(NfsFileSystemOption option) {
    return authOptions.get(option.toString());
  }

  public void setAuthOption(NfsFileSystemOption option, String value) {
    authOptions.put(option.toString(), value);
  }

  private String convertOptionsMapToString(Map<String, String> map) {
    StringBuilder sb = new StringBuilder();
    if (map != null) {
      for (Entry<String, String> entry : map.entrySet()) {
        sb.append(entry.getKey() + "=" + entry.getValue() + "\n");
      }
    }
    return sb.toString();
  }

  private void putOptionsFromStringToMap(LinkedHashMap<String, String> map, String optionsString) {
    map.clear();
    if (optionsString != null) {
      String[] rows = optionsString.split("\n");
      for (String row : rows) {
        if (row.contains("=")) {
          String[] keyValue = row.split("=", 2);
          map.put(keyValue[0], keyValue[1]);
        }
      }
    }
  }

  public NfsFileSystemInfo toFileSystemInfo() {
    return new NfsFileSystemInfo(this);
  }

  @Override
  public int hashCode() {
    return id != null ? id.intValue() : 0;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof NfsFileSystem)) {
      return false;
    }
    NfsFileSystem other = (NfsFileSystem) obj;
    if (id != null && id.equals(other.id)) {
      return true;
    }
    return false;
  }

  // for debug
  public String toString() {
    StringBuffer sbf = new StringBuffer();
    sbf.append("filesystem id: ");
    sbf.append(id);
    sbf.append(", name: ");
    sbf.append(name);
    sbf.append(", url: ");
    sbf.append(url);
    sbf.append(", disabled: ");
    sbf.append(disabled);
    return sbf.toString();
  }
}
