package com.researchspace.service;

/** A deposit problem the user can fix. Its message is localized and safe to show to the user. */
public class DepositValidationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public DepositValidationException(String message) {
    super(message);
  }
}
