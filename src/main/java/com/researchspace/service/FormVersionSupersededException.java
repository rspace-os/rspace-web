package com.researchspace.service;

import lombok.Getter;

/** Thrown when an edit targets a form version that a newer version has replaced. */
@Getter
public class FormVersionSupersededException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final Long formId;

  public FormVersionSupersededException(Long formId) {
    super("Form " + formId + " has been superseded by a newer version");
    this.formId = formId;
  }
}
