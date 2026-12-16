package com.researchspace.service;

/**
 * Thrown by filestore write operations when an item with the same name already exists at the
 * destination. Mapped to HTTP 409 by {@code ApiControllerAdvice}.
 */
public class FilestoreItemExistsException extends RuntimeException {

  public FilestoreItemExistsException(String message) {
    super(message);
  }
}
