package com.researchspace.netfiles;

import com.researchspace.model.User;
import java.util.Objects;
import java.util.Set;

/**
 * The file systems of an NFS export plan that the exporter can currently read, loaded once per
 * request by {@link NfsExportLinkScanner#loadCurrentReadAccess}, the only way to build one.
 */
public final class NfsReadAccess {

  private final User exporter;
  private final Set<Long> readableFileSystemIds;

  NfsReadAccess(User exporter, Set<Long> readableFileSystemIds) {
    this.exporter = Objects.requireNonNull(exporter);
    this.readableFileSystemIds = Set.copyOf(readableFileSystemIds);
  }

  public User getExporter() {
    return exporter;
  }

  public boolean canRead(Long fileSystemId) {
    return readableFileSystemIds.contains(fileSystemId);
  }
}
