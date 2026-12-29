package com.researchspace.service;

/**
 * Thrown when an upload finds no free numbered name for a file whose name is taken at the
 * destination.
 */
public class FilestoreItemExistsException extends RuntimeException {

  public FilestoreItemExistsException(String message) {
    super(message);
  }
}
