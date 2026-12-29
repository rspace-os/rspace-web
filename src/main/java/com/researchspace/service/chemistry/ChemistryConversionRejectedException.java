package com.researchspace.service.chemistry;

/**
 * The chemistry service received the input and could not convert it, as opposed to an outage or
 * another service error.
 */
public class ChemistryConversionRejectedException extends ChemistryClientException {

  public ChemistryConversionRejectedException(Exception cause) {
    super("errors.chemistry.convertFailed", cause);
  }
}
