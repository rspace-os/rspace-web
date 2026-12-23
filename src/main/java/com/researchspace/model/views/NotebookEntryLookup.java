package com.researchspace.model.views;

import com.researchspace.model.record.Record;

/**
 * Result of looking up one notebook entry for a viewer.
 *
 * @param entry the readable entry, or {@code null} when the viewer can read no entry
 * @param notebookIndex the entry's index among all entries of the notebook, or -1 without entry
 */
public record NotebookEntryLookup(Record entry, int notebookIndex) {

  /** A lookup that found no readable entry. */
  public static final NotebookEntryLookup NONE = new NotebookEntryLookup(null, -1);
}
