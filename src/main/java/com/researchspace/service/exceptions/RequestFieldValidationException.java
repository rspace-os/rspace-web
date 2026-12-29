package com.researchspace.service.exceptions;

import org.springframework.validation.BindException;

/**
 * A request field that fails validation only once a service compares it with stored data. It
 * carries the field errors as a {@link BindException} cause, so the API reports it as 400 with the
 * same body as a request validator's errors, and bulk operations report it the same way too.
 */
public class RequestFieldValidationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public RequestFieldValidationException(BindException errors) {
    super(errors.getMessage(), errors);
  }

  public BindException getErrors() {
    return (BindException) getCause();
  }
}
