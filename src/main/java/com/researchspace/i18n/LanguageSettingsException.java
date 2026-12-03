package com.researchspace.i18n;

/** A language preference or language settings change that cannot be applied. */
public final class LanguageSettingsException extends RuntimeException {

  /** Why the change was refused; each reason has a server message. */
  public enum Reason {
    /** The settings would not enable en-US, the fallback language. */
    FALLBACK_REQUIRED("errors.languages.fallbackRequired"),
    /** The default language would not be enabled. */
    DEFAULT_NOT_ENABLED("errors.languages.defaultNotEnabled"),
    /** A language has no shipped message catalog. */
    NOT_SHIPPED("errors.languages.notShipped"),
    /** A person chose a language that is not enabled. */
    NOT_ENABLED("errors.languages.notEnabled"),
    /** People may not choose their own language. */
    USER_CHOICE_DISABLED("errors.languages.userChoiceDisabled"),
    /** The settings changed since the caller read them. */
    STALE("errors.languages.stale");

    private final String errorCode;

    Reason(String errorCode) {
      this.errorCode = errorCode;
    }

    public String errorCode() {
      return errorCode;
    }
  }

  private final Reason reason;

  public LanguageSettingsException(Reason reason) {
    super(reason.errorCode());
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }
}
