package com.researchspace.service.audit.search;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Files chosen for one audit search, with the identity ({@code fileKey}, possibly null) of every
 * file listed when they were chosen.
 */
public final class Selection {
  private final List<File> files;
  private final Map<String, Object> fileKeysByName;

  public Selection(List<File> files, Map<String, Object> fileKeysByName) {
    this.files = List.copyOf(files);
    this.fileKeysByName = Collections.unmodifiableMap(new HashMap<>(fileKeysByName));
  }

  /** The files to read, in listing order. */
  public List<File> getFiles() {
    return files;
  }

  Map<String, Object> getFileKeysByName() {
    return fileKeysByName;
  }
}
