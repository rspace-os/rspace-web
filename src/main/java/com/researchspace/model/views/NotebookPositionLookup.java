package com.researchspace.model.views;

import com.researchspace.model.record.Record;

/**
 * Result of looking up a notebook entry by its index among the entries a viewer can read.
 *
 * @param entry the entry at the requested readable index, or {@code null} when there is none
 * @param notebookIndex the entry's index among all entries of the notebook, or -1 without entry
 * @param readableSeen how many readable entries the lookup walked; without entry, the total
 *     readable count when the whole notebook was walked
 */
public record NotebookPositionLookup(Record entry, int notebookIndex, int readableSeen) {}
