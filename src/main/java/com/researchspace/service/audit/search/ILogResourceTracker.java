package com.researchspace.service.audit.search;

import java.io.File;
import java.util.Collection;

/** Chooses which audit log files a search needs to read. */
public interface ILogResourceTracker {

  /**
   * Selects the files that may hold hits for {@code searchConfig}.
   *
   * @param listed the audit log files currently in the log folder
   * @return the selected files in the order of {@code listed}, and a snapshot of the listing that
   *     {@link #unchanged} compares with a later one
   */
  Selection select(Collection<File> listed, AuditTrailSearchElement searchConfig);

  /**
   * Whether the files listed in {@code selection} are still the same files, so a search read
   * between {@link #select} and this call saw a consistent set. The current file growing is not a
   * change; a rollover, a replaced file, or an added or removed file is.
   */
  boolean unchanged(Selection selection, Collection<File> listedNow);
}
