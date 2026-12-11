package com.researchspace.document.importer;

/**
 * Thrown when a converted Word file cannot replace its target document. The message is already
 * localized for the user.
 */
public class WordReplacementRefusedException extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  public WordReplacementRefusedException(String localizedMessage) {
    super(localizedMessage);
  }
}
